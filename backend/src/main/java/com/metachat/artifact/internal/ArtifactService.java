package com.metachat.artifact.internal;

import com.metachat.artifact.api.ArtifactCreated;
import com.metachat.artifact.api.Artifacts;
import com.metachat.shared.DialogId;
import com.metachat.shared.MetachatProperties;
import lombok.RequiredArgsConstructor;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Locale;
import java.util.NoSuchElementException;
import java.util.Set;
import java.util.UUID;

@Service
@RequiredArgsConstructor
public class ArtifactService implements Artifacts {

    /**
     * MIME-контроль (§7): fail-closed allowlist известных безопасных типов.
     * Denylist не сходится: image/svg+xml, application/xhtml+xml и параметризованные/регистровые
     * варианты активных типов проходили мимо точного списка. Всё неперечисленное → octet-stream.
     */
    private static final Set<String> ALLOWED_MIME = Set.of(
            "image/png", "image/jpeg", "image/gif", "image/webp",
            "application/pdf", "text/plain", "text/csv", "application/json",
            "application/zip", "application/octet-stream");

    private static String sanitizeMime(String mime) {
        if (mime == null) {
            return "application/octet-stream";
        }
        String base = mime.split(";", 2)[0].trim().toLowerCase(Locale.ROOT);
        return ALLOWED_MIME.contains(base) ? base : "application/octet-stream";
    }

    private final ArtifactRepository repository;
    private final MetachatProperties props;
    private final ApplicationEventPublisher events;

    @Override
    @Transactional
    public ArtifactView store(DialogId dialogId, String path, String mime, byte[] content) {
        String safeMime = sanitizeMime(mime);
        ArtifactEntity e = repository.findByDialogIdAndPath(dialogId.value(), path)
                .orElseGet(ArtifactEntity::new);
        // Upsert по (dialogId, path): у загруженной managed-сущности НЕ меняем @Id (Hibernate это запрещает),
        // а перезаписываем её же файл; новый UUID и поля ключа — только для действительно нового артефакта.
        boolean isNew = e.getId() == null;
        String storageId = isNew ? UUID.randomUUID().toString() : e.getId();
        Path dir = Path.of(props.artifacts().dir(), dialogId.value());
        try {
            Files.createDirectories(dir);
            Files.write(dir.resolve(storageId), content);
        } catch (IOException ex) {
            throw new UncheckedIOException("Не удалось сохранить артефакт", ex);
        }
        if (isNew) {
            e.setId(storageId);
            e.setDialogId(dialogId.value());
            e.setPath(path);
        }
        e.setMime(safeMime);
        e.setSize(content.length);
        e.setStorageRef(dialogId.value() + "/" + storageId);
        ArtifactEntity saved = repository.save(e);
        events.publishEvent(new ArtifactCreated(dialogId, storageId, path, safeMime, content.length));
        return toView(saved);
    }

    @Override
    @Transactional(readOnly = true)
    public List<ArtifactView> list(DialogId dialogId) {
        return repository.findByDialogIdOrderByCreatedAtDesc(dialogId.value()).stream()
                .map(ArtifactService::toView)
                .toList();
    }

    @Override
    @Transactional(readOnly = true)
    public ArtifactView meta(String artifactId) {
        return toView(repository.findById(artifactId)
                .orElseThrow(() -> new NoSuchElementException("Артефакт не найден: " + artifactId)));
    }

    @Override
    @Transactional(readOnly = true)
    public ArtifactContent download(String artifactId) {
        ArtifactEntity e = repository.findById(artifactId)
                .orElseThrow(() -> new NoSuchElementException("Артефакт не найден: " + artifactId));
        try {
            byte[] bytes = Files.readAllBytes(Path.of(props.artifacts().dir(), e.getStorageRef()));
            String filename = Path.of(e.getPath()).getFileName().toString();
            return new ArtifactContent(filename, e.getMime(), bytes);
        } catch (IOException ex) {
            throw new UncheckedIOException("Файл артефакта недоступен", ex);
        }
    }

    private static ArtifactView toView(ArtifactEntity e) {
        return new ArtifactView(e.getId(), e.getDialogId(), e.getPath(), e.getMime(),
                e.getSize(), e.getCreatedAt());
    }
}
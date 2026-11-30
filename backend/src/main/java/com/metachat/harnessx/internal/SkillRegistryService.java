package com.metachat.harnessx.internal;

import com.metachat.harnessx.api.Skills;
import com.metachat.shared.DialogId;
import com.metachat.shared.MetachatProperties;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.Comparator;
import java.util.List;
import java.util.NoSuchElementException;
import java.util.Set;
import java.util.stream.Collectors;

/** «Что загружать и кому» — продуктовая логика Java; «как исполнять» — SkillsMiddleware (§6.2). */
@Service
@RequiredArgsConstructor
@Slf4j
public class SkillRegistryService implements Skills {

    private final SkillRepository repository;
    private final MetachatProperties props;

    @Override
    @Transactional
    public SkillView upload(String name, String description, String taskType, String content) {
        if (name == null || !name.matches("[a-z0-9-]{1,64}")) {
            throw new IllegalArgumentException("Имя скилла: [a-z0-9-], например adr-writing");
        }
        if (content == null || !content.contains("---")) {
            throw new IllegalArgumentException("SKILL.md должен содержать frontmatter (---)");
        }
        SkillEntity existing = repository.findById(name).orElse(null);
        SkillEntity e = existing != null ? existing : new SkillEntity();
        e.setName(name);
        e.setDescription(description);
        e.setTaskType(taskType == null || taskType.isBlank() ? "general" : taskType);
        e.setContent(content);
        // Существование уже известно из findById — отдельный existsById не нужен.
        e.setVersion(e.getVersion() + (existing != null ? 1 : 0));
        e.setUpdatedAt(Instant.now());
        return toView(repository.save(e));
    }

    @Override
    @Transactional(readOnly = true)
    public List<SkillView> list() {
        return repository.findAll().stream().map(SkillRegistryService::toView).toList();
    }

    @Override
    @Transactional
    public void delete(String name) {
        if (!repository.existsById(name)) {
            throw new NoSuchElementException("Скилл не найден: " + name);
        }
        repository.deleteById(name);
    }

    @Override
    @Transactional(readOnly = true)
    public List<String> materialize(DialogId dialogId, String taskType) {
        List<SkillEntity> selected = repository.findByEnabledTrue().stream()
                .filter(s -> "general".equals(s.getTaskType()) || s.getTaskType().equals(taskType))
                .toList();
        Path skillsDir = Path.of(props.runtime().workspacesDir(), dialogId.value(), "skills");
        Set<String> selectedNames = selected.stream().map(SkillEntity::getName).collect(Collectors.toSet());
        try {
            Files.createDirectories(skillsDir);
            // Reconcile: runtime грузит весь каталог skills, поэтому удаляем каталоги больше не выбранных
            // скиллов (disabled/deleted/другой taskType) — иначе они продолжают влиять на агента в этом диалоге.
            try (var dirs = Files.newDirectoryStream(skillsDir, Files::isDirectory)) {
                for (Path dir : dirs) {
                    if (!selectedNames.contains(dir.getFileName().toString())) {
                        deleteRecursively(dir);
                    }
                }
            }
            for (SkillEntity skill : selected) {
                Path dir = skillsDir.resolve(skill.getName());
                Files.createDirectories(dir);
                Files.writeString(dir.resolve("SKILL.md"), skill.getContent());
            }
        } catch (IOException e) {
            throw new UncheckedIOException("Не удалось материализовать скиллы", e);
        }
        return selected.isEmpty() ? List.of() : List.of("skills");
    }

    private static void deleteRecursively(Path dir) throws IOException {
        try (var walk = Files.walk(dir)) {
            for (Path p : walk.sorted(Comparator.reverseOrder()).toList()) {
                Files.delete(p);
            }
        }
    }

    private static SkillView toView(SkillEntity e) {
        return new SkillView(e.getName(), e.getDescription(), e.getTaskType(), e.getVersion(),
                e.getContent());
    }
}
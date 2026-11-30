package com.metachat.dialog.internal;

import com.metachat.dialog.api.DialogEvents.DialogDeleted;
import com.metachat.dialog.api.Dialogs;
import com.metachat.shared.DialogId;
import com.metachat.shared.UserId;
import lombok.RequiredArgsConstructor;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.NoSuchElementException;

@Service
@RequiredArgsConstructor
public class DialogService implements Dialogs {

    private final DialogRepository dialogs;
    private final MessageRepository messages;
    private final ApplicationEventPublisher events;

    @Override
    @Transactional
    public DialogView create(UserId owner, String title, String model) {
        DialogEntity e = new DialogEntity();
        e.setId(DialogId.newId().value());
        e.setUserId(owner.value());
        String safeTitle = title == null || title.isBlank() ? "Новый диалог" : title;
        String safeModel = model == null || model.isBlank() ? "GigaChat-2-Max" : model;
        // Границы колонок V1__module_schemas.sql (title VARCHAR(255), model VARCHAR(64)): иначе 500 на insert.
        if (safeTitle.length() > 255) {
            throw new IllegalArgumentException("Название диалога длиннее 255 символов");
        }
        if (safeModel.length() > 64) {
            throw new IllegalArgumentException("Имя модели длиннее 64 символов");
        }
        e.setTitle(safeTitle);
        e.setModel(safeModel);
        return toView(dialogs.save(e));
    }

    @Override
    @Transactional(readOnly = true)
    public List<DialogView> list(UserId owner) {
        return dialogs.findByUserIdOrderByCreatedAtDesc(owner.value()).stream()
                .map(DialogService::toView)
                .toList();
    }

    @Override
    @Transactional(readOnly = true)
    public DialogView get(UserId owner, DialogId id) {
        return toView(requireOwned(owner, id));
    }

    @Override
    @Transactional
    public DialogView rename(UserId owner, DialogId id, String title) {
        // title NOT NULL в DDL: null/blank иначе доходит до flush и даёт 500 вместо 400.
        if (title == null || title.isBlank()) {
            throw new IllegalArgumentException("Название диалога не может быть пустым");
        }
        if (title.length() > 255) {
            throw new IllegalArgumentException("Название диалога длиннее 255 символов");
        }
        DialogEntity e = requireOwned(owner, id);
        e.setTitle(title);
        return toView(e);
    }

    @Override
    @Transactional
    public void delete(UserId owner, DialogId id) {
        DialogEntity e = requireOwned(owner, id);
        messages.deleteByDialogId(id.value());
        dialogs.delete(e);
        events.publishEvent(new DialogDeleted(id, owner));
    }

    private DialogEntity requireOwned(UserId owner, DialogId id) {
        DialogEntity e = dialogs.findById(id.value())
                .orElseThrow(() -> new NoSuchElementException("Диалог не найден: " + id));
        if (!e.getUserId().equals(owner.value())) {
            throw new AccessDeniedException("Чужой диалог");
        }
        return e;
    }

    private static DialogView toView(DialogEntity e) {
        return new DialogView(e.getId(), e.getUserId(), e.getTitle(), e.getModel(),
                e.getStatus(), e.getCreatedAt());
    }
}
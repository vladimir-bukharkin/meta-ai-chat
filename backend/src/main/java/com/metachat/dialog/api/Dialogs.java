package com.metachat.dialog.api;

import com.metachat.shared.DialogId;
import com.metachat.shared.UserId;

import java.time.Instant;
import java.util.List;

/** Публичный API модуля dialog: история и владение (§6, F4). */
public interface Dialogs {

    DialogView create(UserId owner, String title, String model);

    List<DialogView> list(UserId owner);

    /** Проверка владения на каждый вызов (IDOR). */
    DialogView get(UserId owner, DialogId id);

    DialogView rename(UserId owner, DialogId id, String title);

    void delete(UserId owner, DialogId id);

    record DialogView(String id, String userId, String title, String model,
                      String status, Instant createdAt) {}
}
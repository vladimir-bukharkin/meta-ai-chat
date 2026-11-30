package com.metachat.dialog.api;

import com.metachat.shared.DialogId;

import java.time.Instant;
import java.util.List;
import java.util.Map;

/** Продуктовая история сообщений (app-схема), владелец — модуль dialog. */
public interface Messages {

    MessageView appendUser(DialogId dialogId, String userId, String content);

    MessageView appendAssistant(DialogId dialogId, String userId, String content, Map<String, Object> meta);

    List<MessageView> list(DialogId dialogId);

    record MessageView(long id, String dialogId, String role, String content,
                       Map<String, Object> meta, Instant createdAt) {}
}
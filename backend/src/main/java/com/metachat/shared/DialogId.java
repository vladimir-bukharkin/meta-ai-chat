package com.metachat.shared;

import java.util.UUID;
import java.util.regex.Pattern;

/** Идентификатор диалога = thread_id агента. */
public record DialogId(String value) {

    // Прекомпиляция: String.matches компилирует Pattern на каждый запрос, а DialogId валидируется per-request.
    private static final Pattern ID_PATTERN = Pattern.compile("[A-Za-z0-9_-]{1,64}");

    public DialogId {
        if (value == null || !ID_PATTERN.matcher(value).matches()) {
            throw new IllegalArgumentException("Некорректный dialogId");
        }
    }

    public static DialogId newId() {
        return new DialogId("dlg-" + UUID.randomUUID());
    }

    @Override
    public String toString() {
        return value;
    }
}
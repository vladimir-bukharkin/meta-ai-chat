package com.metachat.dialog.api;

import com.metachat.shared.DialogId;
import com.metachat.shared.UserId;

/** Доменные события модуля dialog (кросс-модульные побочные эффекты — только через события). */
public final class DialogEvents {

    private DialogEvents() {}

    public record MessageAppended(DialogId dialogId, UserId userId, String role, long messageId) {}

    public record DialogCompleted(DialogId dialogId, UserId userId) {}

    public record DialogDeleted(DialogId dialogId, UserId userId) {}
}
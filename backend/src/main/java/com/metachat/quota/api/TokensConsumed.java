package com.metachat.quota.api;

import com.metachat.shared.DialogId;
import com.metachat.shared.UserId;

/** Доменное событие: точный usage с вызова модели (из usage_metadata runtime). */
public record TokensConsumed(UserId userId, DialogId dialogId, int input, int output, String model) {
}
package com.metachat.agentgateway.api;

import com.metachat.shared.DialogId;
import com.metachat.shared.UserId;

import java.util.Map;

/** Доменное событие: вызов инструмента агента (потребитель — audit). */
public record ToolCalled(UserId userId, DialogId dialogId, String toolName,
                         Map<String, Object> args, boolean ok) {
}
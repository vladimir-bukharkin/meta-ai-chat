package com.metachat.agentgateway.api;

import com.metachat.shared.DialogId;
import com.metachat.shared.UserId;

/** Публичный API модуля agentgateway: запуск хода агента с потоком событий контракта §5. */
public interface AgentRuns {

    /**
     * Синхронно исполняет ход (вызывается на виртуальном потоке контроллером),
     * события отдаёт в sink. Транспорт (SSE) — ответственность composition-слоя.
     */
    RunResult run(UserId userId, DialogId dialogId, String message, String model, String requestId,
                  EventSink sink);

    /** Диагностика: список моделей, доступных по ключу (прокси /internal/models). */
    java.util.Map<String, Object> availableModels() throws java.io.IOException, InterruptedException;

    /** Итог хода для продуктовой истории (серилизуемый DTO — будущий REST-пейлоад). */
    record RunResult(String assistantText, String stopReason, long totalTokens,
                     java.util.List<com.metachat.harnessx.api.WidgetView> widgets) {

        public RunResult(String assistantText, String stopReason, long totalTokens) {
            this(assistantText, stopReason, totalTokens, java.util.List.of());
        }
    }

    /** Транспорт-независимый приёмник событий. */
    @FunctionalInterface
    interface EventSink {
        void send(String event, Object data);
    }
}
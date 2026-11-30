package com.metachat.agentgateway.internal;

import com.metachat.agentgateway.api.AgentRuns;
import com.metachat.agentgateway.api.ToolCalled;
import com.metachat.artifact.api.Artifacts;
import com.metachat.dialog.api.DialogEvents.DialogDeleted;
import com.metachat.harnessx.api.ContentRouter;
import com.metachat.harnessx.api.Skills;
import com.metachat.harnessx.api.TopicFilter;
import com.metachat.harnessx.api.WidgetView;
import com.metachat.quota.api.QuotaExceededException;
import com.metachat.quota.api.TokenBudgets;
import com.metachat.quota.api.TokensConsumed;
import com.metachat.shared.DialogId;
import com.metachat.shared.UserId;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.modulith.events.ApplicationModuleListener;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/** Оркестрация хода: квота → тема → очередь → runtime → типизация → артефакты → события. */
@Service
@RequiredArgsConstructor
@Slf4j
public class AgentRunService implements AgentRuns {

    private final TokenBudgets quotas;
    private final TopicFilter topicFilter;
    private final Skills skills;
    private final ContentRouter contentRouter;
    private final Artifacts artifacts;
    private final GigaChatQueue queue;
    private final RuntimeClient runtime;
    private final ApplicationEventPublisher events;
    private final PlatformTransactionManager txManager;

    /**
     * AFTER_COMMIT-listener'ы не видят события вне транзакции — публикуем в REQUIRES_NEW.
     * Именно REQUIRES_NEW (не дефолтный REQUIRED): иначе при ambient-транзакции публикация присоединится
     * к ней, и если та откатится, учёт токенов/аудит потеряются молча.
     */
    private void publishInTx(Object event) {
        TransactionTemplate tx = new TransactionTemplate(txManager);
        tx.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
        tx.executeWithoutResult(status -> events.publishEvent(event));
    }

    @Override
    public Map<String, Object> availableModels() throws java.io.IOException, InterruptedException {
        return runtime.models();
    }

    @Override
    public RunResult run(UserId userId, DialogId dialogId, String message, String model,
                         String requestId, EventSink sink) {
        TokenBudgets.BudgetView budget;
        try {
            budget = quotas.check(userId);
        } catch (QuotaExceededException e) {
            sink.send("error", Map.of("code", "QUOTA_EXCEEDED", "message", e.getMessage()));
            return new RunResult("", "quota_exceeded", 0);
        }
        if (!topicFilter.isOnTopic(message)) {
            sink.send("error", Map.of("code", "OFF_TOPIC",
                    "message", "Я помогаю только с вопросами ИТ-архитектуры. Переформулируйте запрос."));
            return new RunResult("", "off_topic", 0);
        }
        if (!queue.tryLockThread(dialogId.value())) {
            sink.send("error", Map.of("code", "UPSTREAM", "message", "Диалог уже обрабатывает другой ход"));
            return new RunResult("", "busy", 0);
        }
        try {
            if (!queue.tryAcquireUser(userId.value(), budget.maxConcurrent())) {
                sink.send("error", Map.of("code", "RATE_LIMITED",
                        "message", "Достигнут лимит одновременных ходов пользователя"));
                return new RunResult("", "rate_limited", 0);
            }
            try {
                sink.send("queued", Map.of("position", queue.waitingCount()));
                queue.acquireStream();
                try {
                    return execute(userId, dialogId, message, model, requestId, budget, sink);
                } finally {
                    queue.releaseStream();
                }
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                sink.send("error", Map.of("code", "UPSTREAM", "message", "Ход прерван"));
                return new RunResult("", "interrupted", 0);
            } finally {
                queue.releaseUser(userId.value());
            }
        } finally {
            queue.unlockThread(dialogId.value());
        }
    }

    private RunResult execute(UserId userId, DialogId dialogId, String message, String model,
                              String requestId, TokenBudgets.BudgetView budget, EventSink sink) {
        List<String> skillSources = skills.materialize(dialogId, "general");
        Map<String, Object> payload = new HashMap<>();
        payload.put("thread_id", dialogId.value());
        payload.put("user_id", userId.value());
        payload.put("message", message);
        payload.put("budget_tokens", budget.budgetForRun());
        payload.put("model", model);
        payload.put("mcp_servers", List.of());
        payload.put("request_id", requestId);
        payload.put("task_type", "general");
        payload.put("skills_sources", skillSources);

        StringBuilder fullText = new StringBuilder();
        ContentRouter.Session session = contentRouter.newSession();
        List<WidgetView> widgets = new java.util.ArrayList<>();
        Map<String, Map<String, Object>> pendingToolArgs = new ConcurrentHashMap<>();
        long[] totalTokens = {0};
        String[] stopReason = {"complete"};

        try {
            runtime.streamChat(payload, requestId, (event, data) -> {
                switch (event) {
                    case "token" -> {
                        String text = String.valueOf(data.getOrDefault("text", ""));
                        fullText.append(text);
                        sink.send("token", data);
                        for (WidgetView widget : session.onText(text)) {
                            widgets.add(widget);
                            sink.send("widget", widget);
                        }
                    }
                    case "usage" -> {
                        int input = ((Number) data.getOrDefault("input", 0)).intValue();
                        int output = ((Number) data.getOrDefault("output", 0)).intValue();
                        totalTokens[0] += input + output;
                        publishInTx(new TokensConsumed(userId, dialogId, input, output,
                                String.valueOf(data.getOrDefault("model", model))));
                        sink.send("usage", data);
                    }
                    case "tool_call" -> {
                        pendingToolArgs.put(String.valueOf(data.get("call_id")), data);
                        sink.send("tool_call", data);
                    }
                    case "tool_result" -> {
                        boolean ok = Boolean.TRUE.equals(data.get("ok"));
                        Map<String, Object> call = pendingToolArgs.remove(String.valueOf(data.get("call_id")));
                        @SuppressWarnings("unchecked")
                        Map<String, Object> args = call != null
                                ? (Map<String, Object>) call.getOrDefault("args", Map.of()) : Map.of();
                        publishInTx(new ToolCalled(userId, dialogId,
                                String.valueOf(data.get("name")), args, ok));
                        sink.send("tool_result", data);
                    }
                    case "artifact" -> {
                        ingestArtifact(dialogId, data);
                        sink.send("artifact", data);
                    }
                    case "done" -> {
                        stopReason[0] = String.valueOf(data.getOrDefault("stop_reason", "complete"));
                        for (WidgetView widget : session.finish()) {
                            widgets.add(widget);
                            sink.send("widget", widget);
                        }
                        sink.send("done", data);
                    }
                    default -> sink.send(event, data);
                }
            });
        } catch (Exception e) {
            log.warn("runtime_stream_failed request_id={} error={}", requestId, e.getMessage());
            sink.send("error", Map.of("code", "UPSTREAM",
                    "message", "Agent-runtime недоступен: " + e.getMessage()));
            return new RunResult(fullText.toString(), "error", totalTokens[0], widgets);
        }
        return new RunResult(fullText.toString(), stopReason[0], totalTokens[0], widgets);
    }

    private void ingestArtifact(DialogId dialogId, Map<String, Object> data) {
        String path = String.valueOf(data.get("path"));
        String mime = String.valueOf(data.getOrDefault("mime", "application/octet-stream"));
        try {
            byte[] bytes = runtime.getFile(dialogId.value(), path);
            artifacts.store(dialogId, path, mime, bytes);
        } catch (Exception e) {
            log.warn("artifact_ingest_failed dialog={} path={} error={}", dialogId, path, e.getMessage());
        }
    }

    /** Удаление диалога → очистка checkpoints/workspace в runtime (событие, не прямой вызов). */
    @ApplicationModuleListener
    public void onDialogDeleted(DialogDeleted event) {
        try {
            runtime.deleteThread(event.dialogId().value());
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("Удаление thread runtime прервано: " + event.dialogId(), e);
        } catch (Exception e) {
            log.warn("runtime_thread_delete_failed dialog={} error={}", event.dialogId(), e.getMessage());
            // Пробрасываем: Modulith помечает публикацию failed и повторит её. Проглоченная ошибка
            // навсегда оставляла checkpoints/workspace удалённого диалога в runtime (данные после удаления).
            throw new IllegalStateException("Не удалось удалить thread runtime: " + event.dialogId(), e);
        }
    }
}
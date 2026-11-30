package com.metachat.web;

import com.metachat.agentgateway.api.AgentRuns;
import com.metachat.dialog.api.Dialogs;
import com.metachat.dialog.api.Messages;
import com.metachat.identity.api.Users;
import com.metachat.shared.DialogId;
import com.metachat.shared.UserId;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.MediaType;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

import java.io.IOException;
import java.util.Map;
import java.util.UUID;

/** composition-слой: SSE-транспорт хода агента (§5.3). Бизнес-логика — в модулях. */
@RestController
@RequestMapping("/api/chat")
@RequiredArgsConstructor
@Slf4j
public class ChatController {

    private final AgentRuns agentRuns;
    private final Dialogs dialogs;
    private final Messages messages;
    private final Users users;

    public record ChatRequest(@NotBlank String dialogId, @NotBlank String message) {}

    @PostMapping(produces = MediaType.TEXT_EVENT_STREAM_VALUE)
    public SseEmitter chat(Authentication auth, @Valid @RequestBody ChatRequest request) {
        UserId userId = new UserId(users.resolve(auth).id());
        DialogId dialogId = new DialogId(request.dialogId());
        Dialogs.DialogView dialog = dialogs.get(userId, dialogId); // владение (IDOR)
        messages.appendUser(dialogId, userId.value(), request.message());

        SseEmitter emitter = new SseEmitter(600_000L);
        String requestId = "req-" + UUID.randomUUID();
        Thread.ofVirtual().name("chat-" + requestId).start(() -> {
            try {
                AgentRuns.RunResult result = agentRuns.run(
                        userId, dialogId, request.message(), dialog.model(), requestId,
                        (event, data) -> send(emitter, event, data));
                if (!result.assistantText().isBlank()) {
                    messages.appendAssistant(dialogId, userId.value(), result.assistantText(),
                            Map.of("stopReason", result.stopReason(),
                                    "totalTokens", result.totalTokens(),
                                    "widgets", result.widgets()));
                }
                emitter.complete();
            } catch (Exception e) {
                log.warn("chat_run_failed request_id={} error={}", requestId, e.getMessage());
                try {
                    send(emitter, "error", Map.of("code", "UPSTREAM", "message", "Внутренняя ошибка"));
                } catch (ClientDisconnectedException ignored) {
                    // клиент уже отключился
                }
                emitter.complete();
            }
        });
        return emitter;
    }

    private void send(SseEmitter emitter, String event, Object data) {
        try {
            emitter.send(SseEmitter.event().name(event).data(data, MediaType.APPLICATION_JSON));
        } catch (IOException | IllegalStateException e) {
            throw new ClientDisconnectedException(e);
        }
    }

    static class ClientDisconnectedException extends RuntimeException {
        ClientDisconnectedException(Throwable cause) {
            super(cause);
        }
    }
}
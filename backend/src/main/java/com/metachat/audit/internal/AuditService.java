package com.metachat.audit.internal;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.metachat.agentgateway.api.ToolCalled;
import com.metachat.artifact.api.ArtifactCreated;
import com.metachat.audit.api.AuditTrail;
import com.metachat.dialog.api.DialogEvents.DialogCompleted;
import com.metachat.dialog.api.DialogEvents.MessageAppended;
import lombok.RequiredArgsConstructor;
import lombok.SneakyThrows;
import org.springframework.data.domain.PageRequest;
import org.springframework.modulith.events.ApplicationModuleListener;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.Map;

/** Потребитель доменных событий: quota/audit не вызываются напрямую (§4.4, правило 2). */
@Service
@RequiredArgsConstructor
public class AuditService implements AuditTrail {

    private final AuditLogRepository repository;
    private final ObjectMapper mapper;

    @Override
    @Transactional
    public void record(String userId, String action, Map<String, Object> payload) {
        AuditLogEntity e = new AuditLogEntity();
        e.setUserId(userId);
        e.setAction(action);
        e.setPayload(writeJson(payload));
        repository.save(e);
    }

    @Override
    @Transactional(readOnly = true)
    public List<AuditEntry> recent(int limit) {
        return repository.findAllByOrderByIdDesc(PageRequest.of(0, Math.min(limit, 500))).stream()
                .map(this::toEntry)
                .toList();
    }

    @ApplicationModuleListener
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void onToolCalled(ToolCalled event) {
        record(event.userId().value(), "tool_call", Map.of(
                "dialogId", event.dialogId().value(),
                "tool", event.toolName(),
                "ok", event.ok(),
                "args", event.args()));
    }

    @ApplicationModuleListener
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void onMessageAppended(MessageAppended event) {
        record(event.userId().value(), "message_appended", Map.of(
                "dialogId", event.dialogId().value(),
                "role", event.role(),
                "messageId", event.messageId()));
    }

    @ApplicationModuleListener
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void onDialogCompleted(DialogCompleted event) {
        record(event.userId().value(), "dialog_completed", Map.of("dialogId", event.dialogId().value()));
    }

    @ApplicationModuleListener
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void onArtifactCreated(ArtifactCreated event) {
        record(null, "artifact_created", Map.of(
                "dialogId", event.dialogId().value(),
                "artifactId", event.artifactId(),
                "path", event.path(),
                "size", event.size()));
    }

    @SneakyThrows
    private String writeJson(Map<String, Object> payload) {
        return mapper.writeValueAsString(payload == null ? Map.of() : payload);
    }

    @SneakyThrows
    private AuditEntry toEntry(AuditLogEntity e) {
        Map<String, Object> payload = e.getPayload() == null ? Map.of()
                : mapper.readValue(e.getPayload(), new TypeReference<>() {});
        return new AuditEntry(e.getId(), e.getUserId(), e.getAction(), payload, e.getTs());
    }
}
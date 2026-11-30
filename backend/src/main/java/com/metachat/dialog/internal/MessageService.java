package com.metachat.dialog.internal;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.metachat.dialog.api.DialogEvents.DialogCompleted;
import com.metachat.dialog.api.DialogEvents.MessageAppended;
import com.metachat.dialog.api.Messages;
import com.metachat.shared.DialogId;
import lombok.RequiredArgsConstructor;
import lombok.SneakyThrows;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.Map;

@Service
@RequiredArgsConstructor
public class MessageService implements Messages {

    private final MessageRepository repository;
    private final ApplicationEventPublisher events;
    private final ObjectMapper mapper;

    @Override
    @Transactional
    public MessageView appendUser(DialogId dialogId, String userId, String content) {
        return append(dialogId, userId, "user", content, Map.of());
    }

    @Override
    @Transactional
    public MessageView appendAssistant(DialogId dialogId, String userId, String content,
                                       Map<String, Object> meta) {
        MessageView view = append(dialogId, userId, "assistant", content, meta);
        events.publishEvent(new DialogCompleted(dialogId, new com.metachat.shared.UserId(userId)));
        return view;
    }

    @Override
    @Transactional(readOnly = true)
    public List<MessageView> list(DialogId dialogId) {
        return repository.findByDialogIdOrderByIdAsc(dialogId.value()).stream()
                .map(this::toView)
                .toList();
    }

    private MessageView append(DialogId dialogId, String userId, String role, String content,
                               Map<String, Object> meta) {
        MessageEntity e = new MessageEntity();
        e.setDialogId(dialogId.value());
        e.setRole(role);
        e.setContent(content);
        e.setMeta(writeJson(meta));
        MessageEntity saved = repository.save(e);
        events.publishEvent(new MessageAppended(dialogId, new com.metachat.shared.UserId(userId),
                role, saved.getId()));
        return toView(saved);
    }

    @SneakyThrows
    private String writeJson(Map<String, Object> meta) {
        return mapper.writeValueAsString(meta == null ? Map.of() : meta);
    }

    @SneakyThrows
    private MessageView toView(MessageEntity e) {
        Map<String, Object> meta = e.getMeta() == null ? Map.of()
                : mapper.readValue(e.getMeta(), new TypeReference<>() {});
        return new MessageView(e.getId(), e.getDialogId(), e.getRole(), e.getContent(),
                meta, e.getCreatedAt());
    }
}
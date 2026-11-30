package com.metachat.harnessx.internal;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.metachat.harnessx.api.McpRegistry;
import lombok.RequiredArgsConstructor;
import lombok.SneakyThrows;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.util.List;
import java.util.Map;
import java.util.NoSuchElementException;
import java.util.UUID;

@Service
@RequiredArgsConstructor
public class McpRegistryService implements McpRegistry {

    private final McpServerRepository repository;
    private final McpHost host;
    private final ObjectMapper mapper;

    @Override
    @Transactional
    public ServerView register(String name, String transport, String url, Map<String, Object> config) {
        McpServerEntity e = new McpServerEntity();
        e.setId(UUID.randomUUID().toString());
        e.setName(name);
        e.setTransport(transport);
        e.setUrl(url);
        e.setConfig(writeJson(config));
        ServerView view = toView(repository.save(e));
        bumpVersionAfterCommit();
        return view;
    }

    @Override
    @Transactional(readOnly = true)
    public List<ServerView> list() {
        return repository.findAll().stream().map(this::toView).toList();
    }

    @Override
    @Transactional
    public ServerView setEnabled(String id, boolean enabled) {
        McpServerEntity e = repository.findById(id)
                .orElseThrow(() -> new NoSuchElementException("MCP-сервер не найден: " + id));
        e.setEnabled(enabled);
        bumpVersionAfterCommit();
        return toView(e);
    }

    @Override
    @Transactional
    public void delete(String id) {
        repository.deleteById(id);
        bumpVersionAfterCommit();
    }

    /**
     * Инвалидация манифеста — только после commit: иначе параллельный rebuild кэширует ещё не видимые
     * в READ_COMMITTED изменения под уже новой версией, и манифест навсегда остаётся stale.
     */
    private void bumpVersionAfterCommit() {
        if (TransactionSynchronizationManager.isSynchronizationActive()) {
            TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                @Override
                public void afterCommit() {
                    host.bumpVersion();
                }
            });
        } else {
            host.bumpVersion();
        }
    }

    @SneakyThrows
    private String writeJson(Map<String, Object> config) {
        return mapper.writeValueAsString(config == null ? Map.of() : config);
    }

    @SneakyThrows
    private ServerView toView(McpServerEntity e) {
        Map<String, Object> config = e.getConfig() == null ? Map.of()
                : mapper.readValue(e.getConfig(), new TypeReference<>() {});
        return new ServerView(e.getId(), e.getName(), e.getTransport(), e.getUrl(), config, e.isEnabled());
    }
}
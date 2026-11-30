package com.metachat.harnessx.api;

import java.util.List;
import java.util.Map;

/** Реестр MCP-серверов (F8, каркас): CRUD для админки, выдача конфигурации. */
public interface McpRegistry {

    ServerView register(String name, String transport, String url, Map<String, Object> config);

    List<ServerView> list();

    ServerView setEnabled(String id, boolean enabled);

    void delete(String id);

    record ServerView(String id, String name, String transport, String url,
                      Map<String, Object> config, boolean enabled) {}
}
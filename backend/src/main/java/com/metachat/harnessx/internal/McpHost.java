package com.metachat.harnessx.internal;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.metachat.harnessx.api.Tools.ToolDescriptor;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.MediaType;
import org.springframework.http.client.ClientHttpRequestFactory;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * MCP-хост каркаса MVP (§11.5): JSON-RPC over HTTP (streamable), initialize/tools/list/tools/call.
 * Креды источников — только в Java-контуре; allowlist read-only инструментов из config сервера.
 * Transport stdio/sse — после MVP (каркас принимает запись, но подключение не выполняет).
 */
@Component
@RequiredArgsConstructor
@Slf4j
public class McpHost {

    private final ObjectMapper mapper;
    // Конечные таймауты: зависший MCP-URL иначе навсегда блокирует synchronized ToolGatewayService (DoS потоков).
    private final RestClient rest = RestClient.builder().requestFactory(mcpRequestFactory()).build();
    private final AtomicInteger manifestVersion = new AtomicInteger();

    private static ClientHttpRequestFactory mcpRequestFactory() {
        SimpleClientHttpRequestFactory factory = new SimpleClientHttpRequestFactory();
        factory.setConnectTimeout(Duration.ofSeconds(5));
        factory.setReadTimeout(Duration.ofSeconds(30));
        return factory;
    }

    public int manifestVersion() {
        return manifestVersion.get();
    }

    public void bumpVersion() {
        manifestVersion.incrementAndGet();
    }

    @SuppressWarnings("unchecked")
    public List<ToolDescriptor> discoverTools(McpServerEntity server) {
        if (!"http".equals(server.getTransport())) {
            log.info("mcp_transport_unsupported server={} transport={}", server.getName(), server.getTransport());
            return List.of();
        }
        Map<String, Object> config = readConfig(server);
        List<String> allowlist = (List<String>) config.getOrDefault("read_only_allowlist", List.of());
        String sessionId = initialize(server.getUrl());
        Map<String, Object> result = rpc(server.getUrl(), sessionId, "tools/list", Map.of());
        List<Map<String, Object>> tools = (List<Map<String, Object>>) result.getOrDefault("tools", List.of());
        List<ToolDescriptor> descriptors = new ArrayList<>();
        for (Map<String, Object> tool : tools) {
            String name = String.valueOf(tool.get("name"));
            if (!allowlist.contains(name)) {
                continue; // allowlist: на старте только read-only (§11.5, шаг 3)
            }
            Map<String, Object> schema = (Map<String, Object>) tool.getOrDefault("inputSchema", Map.of());
            descriptors.add(new ToolDescriptor(name,
                    String.valueOf(tool.getOrDefault("description", "")), schema, server.getName(), true));
        }
        return descriptors;
    }

    @SuppressWarnings("unchecked")
    public String callTool(McpServerEntity server, String toolName, Map<String, Object> args) {
        String sessionId = initialize(server.getUrl());
        Map<String, Object> result = rpc(server.getUrl(), sessionId, "tools/call",
                Map.of("name", toolName, "arguments", args));
        if (Boolean.TRUE.equals(result.get("isError"))) {
            throw new IllegalStateException("MCP-инструмент вернул ошибку: " + result);
        }
        List<Map<String, Object>> content = (List<Map<String, Object>>) result.getOrDefault("content", List.of());
        StringBuilder text = new StringBuilder();
        for (Map<String, Object> block : content) {
            if ("text".equals(block.get("type"))) {
                text.append(block.get("text"));
            }
        }
        return text.toString();
    }

    private String initialize(String url) {
        var response = rest.post()
                .uri(url)
                .contentType(MediaType.APPLICATION_JSON)
                .accept(MediaType.APPLICATION_JSON)
                .body(Map.of(
                        "jsonrpc", "2.0", "id", 1, "method", "initialize",
                        "params", Map.of(
                                "protocolVersion", "2025-06-18",
                                "capabilities", Map.of(),
                                "clientInfo", Map.of("name", "metachat", "version", "0.1.0"))))
                .retrieve()
                .toEntity(Map.class);
        String sessionId = response.getHeaders().getFirst("Mcp-Session-Id");
        // MCP lifecycle (2025-06-18): после initialize клиент обязан отправить notifications/initialized
        // до любых запросов — spec-совместимые серверы иначе отклоняют tools/list и tools/call.
        var notify = rest.post()
                .uri(url)
                .contentType(MediaType.APPLICATION_JSON)
                .accept(MediaType.APPLICATION_JSON);
        if (sessionId != null) {
            notify = notify.header("Mcp-Session-Id", sessionId);
        }
        notify.body(Map.of("jsonrpc", "2.0", "method", "notifications/initialized"))
                .retrieve()
                .toBodilessEntity();
        return sessionId;
    }

    @SuppressWarnings("unchecked")
    private Map<String, Object> rpc(String url, String sessionId, String method, Map<String, Object> params) {
        var spec = rest.post()
                .uri(url)
                .contentType(MediaType.APPLICATION_JSON)
                .accept(MediaType.APPLICATION_JSON);
        if (sessionId != null) {
            spec = spec.header("Mcp-Session-Id", sessionId);
        }
        Map<String, Object> response = spec
                .body(Map.of("jsonrpc", "2.0", "id", 2, "method", method, "params", params))
                .retrieve()
                .body(Map.class);
        if (response == null) {
            throw new IllegalStateException("MCP-сервер вернул пустой ответ: " + url);
        }
        if (response.containsKey("error")) {
            throw new IllegalStateException("MCP JSON-RPC error: " + response.get("error"));
        }
        return (Map<String, Object>) response.getOrDefault("result", Map.of());
    }

    private Map<String, Object> readConfig(McpServerEntity server) {
        try {
            return server.getConfig() == null ? Map.of()
                    : mapper.readValue(server.getConfig(), new TypeReference<>() {});
        } catch (Exception e) {
            return Map.of();
        }
    }
}
package com.metachat;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.http.HttpMethod;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

import java.io.IOException;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Сквозной сценарий §5.3 на dev-контуре: Java (H2, mock-auth) + stub agent-runtime.
 * Проверяет: SSE-проксирование, историю, usage-события → квоту, отсечение по квоте.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class ChatEndToEndTest {

    static HttpServer runtimeStub;
    static Path tempDir;

    static {
        try {
            tempDir = Files.createTempDirectory("metachat-e2e");
            runtimeStub = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
            runtimeStub.createContext("/internal/chat", exchange -> {
                byte[] body = ("""
                        event: token
                        data: {"text": "Схема:\\n```mermaid\\nflowchart LR\\n  A --> B\\n```\\n"}

                        event: token
                        data: {"text": "Готово."}

                        event: usage
                        data: {"input": 120, "output": 80, "total": 200, "model": "GigaChat-2-Max"}

                        event: done
                        data: {"thread_id": "dlg", "stop_reason": "complete"}

                        """).getBytes(StandardCharsets.UTF_8);
                exchange.getResponseHeaders().set("Content-Type", "text/event-stream");
                exchange.sendResponseHeaders(200, body.length);
                try (OutputStream os = exchange.getResponseBody()) {
                    os.write(body);
                }
            });
            runtimeStub.createContext("/internal/models", exchange -> {
                byte[] body = "{\"models\":[]}".getBytes(StandardCharsets.UTF_8);
                exchange.sendResponseHeaders(200, body.length);
                try (OutputStream os = exchange.getResponseBody()) {
                    os.write(body);
                }
            });
            runtimeStub.start();
        } catch (IOException e) {
            throw new ExceptionInInitializerError(e);
        }
    }

    @DynamicPropertySource
    static void props(DynamicPropertyRegistry registry) {
        registry.add("metachat.runtime.base-url",
                () -> "http://127.0.0.1:" + runtimeStub.getAddress().getPort());
        registry.add("metachat.runtime.workspaces-dir", () -> tempDir.resolve("ws").toString());
        registry.add("metachat.artifacts.dir", () -> tempDir.resolve("art").toString());
    }

    @AfterAll
    static void tearDown() {
        runtimeStub.stop(0);
    }

    @LocalServerPort
    private int port;

    private TestHttp http;
    private final ObjectMapper mapper = new ObjectMapper();

    @BeforeEach
    void setUp() {
        http = new TestHttp(port);
    }

    @Test
    @SuppressWarnings("unchecked")
    void fullChatScenario() throws Exception {
        TestHttp.Response created = http.post("/api/dialogs", "dev-architect", "{\"title\":\"E2E\"}");
        assertThat(created.status()).isEqualTo(200);
        String dialogId = String.valueOf(mapper.readValue(created.body(), Map.class).get("id"));

        TestHttp.Response stream = http.post("/api/chat", "dev-architect",
                "{\"dialogId\":\"" + dialogId + "\",\"message\":\"Спроектируй интеграцию\"}");
        assertThat(stream.status()).isEqualTo(200);
        assertThat(stream.body()).contains("token").contains("done").contains("widget");

        TestHttp.Response detail = http.get("/api/dialogs/" + dialogId, "dev-architect");
        var messages = (List<Map<String, Object>>) mapper.readValue(detail.body(), Map.class).get("messages");
        assertThat(messages).anySatisfy(m -> {
            assertThat(m.get("role")).isEqualTo("assistant");
            assertThat(String.valueOf(m.get("content"))).contains("```mermaid");
            // виджеты персистятся в meta — UI рендерит их и при открытии истории
            var meta = (Map<String, Object>) m.get("meta");
            var widgets = (List<Map<String, Object>>) meta.get("widgets");
            assertThat(widgets).hasSize(1);
            assertThat(widgets.get(0).get("type")).isEqualTo("diagram");
        });

        // usage-событие → асинхронный listener квоты (outbox)
        long deadline = System.currentTimeMillis() + 5000;
        long dailyUsed = 0;
        while (System.currentTimeMillis() < deadline) {
            TestHttp.Response usage = http.get("/api/usage/me", "dev-architect");
            dailyUsed = ((Number) mapper.readValue(usage.body(), Map.class).get("dailyUsed")).longValue();
            if (dailyUsed >= 200) {
                break;
            }
            Thread.sleep(100);
        }
        assertThat(dailyUsed).isEqualTo(200);

        // квота исчерпана → отсечение до вызова runtime
        http.exchange(HttpMethod.PUT, "/api/admin/quotas/dev-architect", "dev-admin",
                "{\"dailyTokens\":200,\"monthlyTokens\":3000000,\"maxConcurrent\":2}");
        TestHttp.Response blocked = http.post("/api/chat", "dev-architect",
                "{\"dialogId\":\"" + dialogId + "\",\"message\":\"Ещё вопрос\"}");
        assertThat(blocked.body()).contains("QUOTA_EXCEEDED");
    }
}
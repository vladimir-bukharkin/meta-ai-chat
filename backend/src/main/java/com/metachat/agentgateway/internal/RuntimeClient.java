package com.metachat.agentgateway.internal;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.metachat.shared.MetachatProperties;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.Map;
import java.util.function.BiConsumer;

/** RestClient внутреннего контракта §5: SSE-стрим, файлы workspace, lifecycle тредов. */
@Component
@RequiredArgsConstructor
public class RuntimeClient {

    private final MetachatProperties props;
    private final ObjectMapper mapper;
    private final HttpClient http = HttpClient.newBuilder()
            .version(HttpClient.Version.HTTP_1_1) // uvicorn/h11 не принимает h2c upgrade
            .connectTimeout(Duration.ofSeconds(10))
            .build();

    /** Стриминг /internal/chat: парсинг SSE-кадров, heartbeat игнорируется. */
    public void streamChat(Map<String, Object> payload, String requestId,
                           BiConsumer<String, Map<String, Object>> onEvent)
            throws IOException, InterruptedException {
        HttpRequest request = HttpRequest.newBuilder()
                .uri(URI.create(props.runtime().baseUrl() + "/internal/chat"))
                .header("Content-Type", "application/json")
                .header("Accept", "text/event-stream")
                .header("X-Service-Token", props.serviceToken())
                .header("X-Request-Id", requestId)
                .POST(HttpRequest.BodyPublishers.ofString(mapper.writeValueAsString(payload)))
                .build();
        HttpResponse<java.io.InputStream> response =
                http.send(request, HttpResponse.BodyHandlers.ofInputStream());
        if (response.statusCode() != 200) {
            // Закрываем тело и на ошибке: иначе keep-alive соединение не освобождается (утечка на каждый 401/5xx).
            response.body().close();
            throw new IOException("runtime /internal/chat → HTTP " + response.statusCode());
        }
        try (BufferedReader reader = new BufferedReader(
                new InputStreamReader(response.body(), StandardCharsets.UTF_8))) {
            String event = null;
            String line;
            while ((line = reader.readLine()) != null) {
                if (line.startsWith(":")) {
                    continue; // heartbeat
                }
                if (line.startsWith("event: ")) {
                    event = line.substring(7).trim();
                } else if (line.startsWith("data: ") && event != null) {
                    Map<String, Object> data = mapper.readValue(line.substring(6),
                            new TypeReference<>() {});
                    onEvent.accept(event, data);
                    event = null;
                }
            }
        }
    }

    public byte[] getFile(String threadId, String path) throws IOException, InterruptedException {
        String url = props.runtime().baseUrl() + "/internal/threads/" + threadId + "/files?path="
                + URLEncoder.encode(path, StandardCharsets.UTF_8);
        HttpRequest request = HttpRequest.newBuilder()
                .uri(URI.create(url))
                .header("X-Service-Token", props.serviceToken())
                .GET()
                .build();
        HttpResponse<byte[]> response = http.send(request, HttpResponse.BodyHandlers.ofByteArray());
        if (response.statusCode() != 200) {
            throw new IOException("runtime file " + path + " → HTTP " + response.statusCode());
        }
        return response.body();
    }

    public void deleteThread(String threadId) throws IOException, InterruptedException {
        HttpRequest request = HttpRequest.newBuilder()
                .uri(URI.create(props.runtime().baseUrl() + "/internal/threads/" + threadId))
                .header("X-Service-Token", props.serviceToken())
                .DELETE()
                .build();
        HttpResponse<Void> response = http.send(request, HttpResponse.BodyHandlers.discarding());
        int status = response.statusCode();
        // 404 = уже удалён (идемпотентно); прочие не-200 — ошибка, чтобы listener мог повторить, а не глотал.
        if (status != 200 && status != 404) {
            throw new IOException("runtime delete thread " + threadId + " → HTTP " + status);
        }
    }

    @SuppressWarnings("unchecked")
    public Map<String, Object> models() throws IOException, InterruptedException {
        HttpRequest request = HttpRequest.newBuilder()
                .uri(URI.create(props.runtime().baseUrl() + "/internal/models"))
                .header("X-Service-Token", props.serviceToken())
                .GET()
                .build();
        HttpResponse<String> response = http.send(request, HttpResponse.BodyHandlers.ofString());
        if (response.statusCode() != 200) {
            throw new IOException("runtime /internal/models → HTTP " + response.statusCode());
        }
        return mapper.readValue(response.body(), Map.class);
    }
}
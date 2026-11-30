package com.metachat.harnessx.internal;

import com.metachat.shared.MetachatProperties;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.MediaType;
import org.springframework.http.client.ClientHttpRequestFactory;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.util.LinkedMultiValueMap;
import org.springframework.util.MultiValueMap;
import org.springframework.web.client.RestClient;

import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Минимальный клиент GigaChat для классификатора темы (Lite, §11.4 J11).
 * TLS к Сберу требует CA Минцифры в truststore JVM (prod-настройка, §7.4).
 */
@Component
@RequiredArgsConstructor
@Slf4j
public class GigaChatClient {

    private final MetachatProperties props;
    // Конечные таймауты: зависший auth/completions иначе держит монитор accessToken() и блокирует все чаты.
    private final RestClient rest = RestClient.builder().requestFactory(gigaChatRequestFactory()).build();

    private String accessToken;
    private Instant tokenExpiresAt = Instant.EPOCH;

    private static ClientHttpRequestFactory gigaChatRequestFactory() {
        SimpleClientHttpRequestFactory factory = new SimpleClientHttpRequestFactory();
        factory.setConnectTimeout(Duration.ofSeconds(5));
        factory.setReadTimeout(Duration.ofSeconds(15));
        return factory;
    }

    @SuppressWarnings("unchecked")
    public String complete(String model, String systemPrompt, String userMessage) {
        String token = accessToken();
        Map<String, Object> body = Map.of(
                "model", model,
                "messages", List.of(
                        Map.of("role", "system", "content", systemPrompt),
                        Map.of("role", "user", "content", userMessage)),
                "temperature", 0.0,
                "max_tokens", 8);
        Map<String, Object> response = rest.post()
                .uri(props.gigachat().baseUrl() + "/chat/completions")
                .header("Authorization", "Bearer " + token)
                .header("X-Request-ID", UUID.randomUUID().toString())
                .contentType(MediaType.APPLICATION_JSON)
                .body(body)
                .retrieve()
                .body(Map.class);
        // Форма ответа не гарантирована (пустое тело, пустой choices при фильтрации, нет content):
        // controlled failure вместо NPE/IOOBE/строки "null", которую классификатор принял бы за метку.
        if (response == null) {
            throw new IllegalStateException("GigaChat: пустой ответ классификатора");
        }
        if (!(response.get("choices") instanceof List<?> choices) || choices.isEmpty()) {
            throw new IllegalStateException("GigaChat: пустой choices в ответе классификатора");
        }
        if (!(choices.get(0) instanceof Map<?, ?> choice)
                || !(choice.get("message") instanceof Map<?, ?> message)
                || message.get("content") == null) {
            throw new IllegalStateException("GigaChat: нет content в ответе классификатора");
        }
        return String.valueOf(message.get("content"));
    }

    @SuppressWarnings("unchecked")
    private synchronized String accessToken() {
        if (accessToken != null && Instant.now().isBefore(tokenExpiresAt)) {
            return accessToken;
        }
        String credentials = System.getenv(props.gigachat().credentialsEnv());
        if (credentials == null || credentials.isBlank()) {
            throw new IllegalStateException("GigaChat credentials не заданы (env "
                    + props.gigachat().credentialsEnv() + ")");
        }
        MultiValueMap<String, String> form = new LinkedMultiValueMap<>();
        form.add("scope", props.gigachat().scope());
        Map<String, Object> response = rest.post()
                .uri(props.gigachat().authUrl())
                .header("Authorization", "Basic " + credentials)
                .header("RqUID", UUID.randomUUID().toString())
                .contentType(MediaType.APPLICATION_FORM_URLENCODED)
                .body(form)
                .retrieve()
                .body(Map.class);
        if (response == null || response.get("access_token") == null) {
            throw new IllegalStateException("GigaChat auth: нет access_token в ответе");
        }
        accessToken = String.valueOf(response.get("access_token"));
        long expiresAtMs = response.get("expires_at") instanceof Number n ? n.longValue() : 0L;
        tokenExpiresAt = Instant.ofEpochMilli(expiresAtMs).minusSeconds(60);
        return accessToken;
    }
}
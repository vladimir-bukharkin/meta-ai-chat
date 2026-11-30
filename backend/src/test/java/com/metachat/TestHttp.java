package com.metachat;

import org.springframework.http.HttpMethod;
import org.springframework.web.client.RestClient;

import java.io.IOException;
import java.nio.charset.StandardCharsets;

/** Мини HTTP-клиент тестов на RestClient (Boot 4: TestRestTemplate вынесен в отдельный модуль). */
final class TestHttp {

    record Response(int status, String body) {}

    private final RestClient client = RestClient.create();
    private final int port;

    TestHttp(int port) {
        this.port = port;
    }

    Response exchange(HttpMethod method, String path, String bearer, String jsonBody) {
        var spec = client.method(method).uri("http://localhost:" + port + path);
        if (bearer != null) {
            spec = spec.header("Authorization", "Bearer " + bearer);
        }
        if (jsonBody != null) {
            spec = spec.header("Content-Type", "application/json").body(jsonBody);
        }
        return spec.exchange((request, response) -> {
            try {
                String body = new String(response.getBody().readAllBytes(), StandardCharsets.UTF_8);
                return new Response(response.getStatusCode().value(), body);
            } catch (IOException e) {
                throw new RuntimeException(e);
            }
        });
    }

    Response get(String path, String bearer) {
        return exchange(HttpMethod.GET, path, bearer, null);
    }

    Response post(String path, String bearer, String json) {
        return exchange(HttpMethod.POST, path, bearer, json);
    }
}
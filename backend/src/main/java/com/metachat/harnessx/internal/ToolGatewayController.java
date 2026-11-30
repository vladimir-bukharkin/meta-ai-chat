package com.metachat.harnessx.internal;

import com.fasterxml.jackson.annotation.JsonProperty;
import com.metachat.harnessx.api.Tools;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;

/** Внутренние эндпоинты для Python ToolProxy (X-Service-Token, роль service). */
@RestController
@RequestMapping("/internal/tools")
@RequiredArgsConstructor
public class ToolGatewayController {

    private final Tools tools;

    @GetMapping("/manifest")
    public Tools.ToolManifestView manifest() {
        return tools.manifest();
    }

    @PostMapping("/{name}")
    public Tools.InvocationResult invoke(@PathVariable String name, @RequestBody InvokeRequest request) {
        return tools.invoke(name, request.args(), request.userId(), request.threadId(), request.requestId());
    }

    // Python шлёт snake_case (docs/contract.md §3): без @JsonProperty корреляционные поля приходили null.
    public record InvokeRequest(Map<String, Object> args,
                                @JsonProperty("thread_id") String threadId,
                                @JsonProperty("user_id") String userId,
                                @JsonProperty("request_id") String requestId) {}
}
package com.metachat.shared;

import org.springframework.boot.context.properties.ConfigurationProperties;

/** Сквозная конфигурация продукта (без доменной логики). */
@ConfigurationProperties(prefix = "metachat")
public record MetachatProperties(
        Security security,
        String serviceToken,
        Runtime runtime,
        GigaChat gigachat,
        Quota quota,
        Artifacts artifacts,
        Cors cors
) {
    public record Security(String mode) {}

    public record Runtime(String baseUrl, String workspacesDir) {}

    public record GigaChat(
            int streams,
            boolean classifierEnabled,
            String classifierModel,
            String baseUrl,
            String authUrl,
            String scope,
            String credentialsEnv
    ) {}

    public record Quota(long defaultDailyTokens, long defaultMonthlyTokens,
                        int defaultMaxConcurrent, int perRunBudget) {}

    public record Artifacts(String dir) {}

    public record Cors(String allowedOrigins) {}
}
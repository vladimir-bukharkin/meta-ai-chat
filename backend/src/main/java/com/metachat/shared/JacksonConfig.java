package com.metachat.shared;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * Boot 4 автоконфигурирует Jackson 3 (tools.jackson) для HTTP; доменный JSON
 * (meta сообщений, конфиг MCP, JSON Schema-валидация networknt) — на Jackson 2.
 */
@Configuration
public class JacksonConfig {

    @Bean
    ObjectMapper objectMapper() {
        return new ObjectMapper().findAndRegisterModules();
    }
}
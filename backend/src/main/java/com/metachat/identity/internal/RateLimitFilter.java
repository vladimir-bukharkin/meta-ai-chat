package com.metachat.identity.internal;

import io.github.bucket4j.Bandwidth;
import io.github.bucket4j.Bucket;
import io.github.bucket4j.Refill;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.http.server.RequestPath;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;
import org.springframework.web.util.pattern.PathPattern;
import org.springframework.web.util.pattern.PathPatternParser;

import java.io.IOException;
import java.time.Duration;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/** Rate-limit per user (Bucket4j): защита API от DoS (§7, уровень 2). */
@Component
public class RateLimitFilter extends OncePerRequestFilter {

    private static final int REQUESTS_PER_MINUTE = 120;
    private static final PathPattern API_PATH = PathPatternParser.defaultInstance.parse("/api/**");
    private final Map<String, Bucket> buckets = new ConcurrentHashMap<>();

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response,
                                    FilterChain chain) throws ServletException, IOException {
        // Декодированный путь (как у authorization): percent-escape префикса не обходит лимит.
        if (API_PATH.matches(RequestPath.parse(request.getRequestURI(), request.getContextPath()))) {
            Authentication auth = SecurityContextHolder.getContext().getAuthentication();
            // Лимитируем только аутентифицированных пользователей: анонимный трафик отклоняет authorization,
            // а ключевание по remoteAddr для анонимов давало неограниченный рост карты (DoS по памяти).
            if (auth != null && auth.isAuthenticated()) {
                Bucket bucket = buckets.computeIfAbsent(auth.getName(), k -> Bucket.builder()
                        .addLimit(Bandwidth.classic(REQUESTS_PER_MINUTE,
                                Refill.greedy(REQUESTS_PER_MINUTE, Duration.ofMinutes(1))))
                        .build());
                if (!bucket.tryConsume(1)) {
                    response.setStatus(429);
                    response.setContentType("application/json;charset=UTF-8");
                    response.getWriter().write("{\"code\":\"RATE_LIMITED\",\"message\":\"Слишком много запросов\"}");
                    return;
                }
            }
        }
        chain.doFilter(request, response);
    }
}
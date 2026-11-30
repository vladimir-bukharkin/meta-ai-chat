package com.metachat.identity.internal;

import com.metachat.shared.MetachatProperties;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import lombok.RequiredArgsConstructor;
import org.springframework.http.server.RequestPath;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;
import org.springframework.web.util.pattern.PathPattern;
import org.springframework.web.util.pattern.PathPatternParser;

import java.io.IOException;
import java.security.MessageDigest;
import java.nio.charset.StandardCharsets;
import java.util.List;

/** Аутентификация внутренних машинных эндпоинтов /internal/** (ToolGateway для Python). */
@Component
@RequiredArgsConstructor
public class ServiceTokenFilter extends OncePerRequestFilter {

    private static final PathPattern INTERNAL_PATH =
            PathPatternParser.defaultInstance.parse("/internal/**");

    private final MetachatProperties props;

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response,
                                    FilterChain chain) throws ServletException, IOException {
        // Декодированный путь (как у authorization-матчера), а не сырой URI: percent-escape не обходит контроль.
        if (INTERNAL_PATH.matches(RequestPath.parse(request.getRequestURI(), request.getContextPath()))) {
            String token = request.getHeader("X-Service-Token");
            String configured = props.serviceToken();
            // Fail-closed: пустой секрет (например, unset SERVICE_TOKEN в compose) не аутентифицирует никого.
            if (token != null && !token.isBlank() && configured != null && !configured.isBlank()
                    && MessageDigest.isEqual(
                            token.getBytes(StandardCharsets.UTF_8),
                            configured.getBytes(StandardCharsets.UTF_8))) {
                var auth = new UsernamePasswordAuthenticationToken(
                        "agent-runtime", null, List.of(new SimpleGrantedAuthority("ROLE_service")));
                SecurityContextHolder.getContext().setAuthentication(auth);
            }
        }
        chain.doFilter(request, response);
    }
}
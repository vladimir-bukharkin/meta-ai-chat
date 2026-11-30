package com.metachat.harnessx.internal;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.metachat.harnessx.api.ContentRouter;
import com.metachat.harnessx.api.WidgetView;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Гибрид A+D (§5.4): fenced-протокол + эвристики.
 * Невалидный/сломанный блок → fallback code (пользователь видит исходник, ничего не теряется).
 */
@Component
@RequiredArgsConstructor
public class ContentRouterImpl implements ContentRouter {

    private static final int MAX_PAYLOAD_BYTES = 64 * 1024;
    private static final Pattern FENCE = Pattern.compile(
            "```([a-zA-Z0-9_+-]*)[^\\n]*\\n(.*?)```", Pattern.DOTALL);
    private static final Pattern PIPE_TABLE = Pattern.compile(
            "(?:^\\|[^\\n]*\\|\\s*\\n){2,}", Pattern.MULTILINE);

    private final ObjectMapper mapper;

    @Override
    public Session newSession() {
        return new SessionImpl();
    }

    private class SessionImpl implements Session {
        private final StringBuilder buffer = new StringBuilder();
        private int scanFrom = 0;
        private int widgetCounter = 0;

        @Override
        public List<WidgetView> onText(String delta) {
            buffer.append(delta);
            List<WidgetView> widgets = new ArrayList<>();
            // Инкрементально: ищем с конца последнего закрытого fence, а не пересканируем весь буфер
            // на каждый delta (иначе O(n²) на длинном стриме). Незакрытый fence остаётся в области поиска.
            Matcher m = FENCE.matcher(buffer);
            m.region(scanFrom, buffer.length());
            while (m.find()) {
                WidgetView widget = parseFence(m.group(1), m.group(2), m.start(), m.end());
                if (widget != null) {
                    widgets.add(widget);
                }
                scanFrom = m.end();
            }
            return widgets;
        }

        @Override
        public List<WidgetView> finish() {
            List<WidgetView> widgets = new ArrayList<>();
            // Эвристика D: pipe-таблицы Markdown вне fenced-блоков
            String text = buffer.toString();
            Matcher m = PIPE_TABLE.matcher(text);
            while (m.find()) {
                if (insideFence(text, m.start())) {
                    continue;
                }
                WidgetView widget = parsePipeTable(m.group(), m.start(), m.end());
                if (widget != null) {
                    widgets.add(widget);
                }
            }
            return widgets;
        }

        private boolean insideFence(String text, int pos) {
            int fences = 0;
            int idx = 0;
            while ((idx = text.indexOf("```", idx)) != -1 && idx < pos) {
                fences++;
                idx += 3;
            }
            return fences % 2 == 1;
        }

        private WidgetView parseFence(String lang, String body, int start, int end) {
            if (body.getBytes(java.nio.charset.StandardCharsets.UTF_8).length > MAX_PAYLOAD_BYTES) {
                return null; // лимит размера: остаётся текстом
            }
            String marker = lang.toLowerCase();
            return switch (marker) {
                case "mermaid" -> widget("diagram", "mermaid", body.strip(), start, end);
                case "vega-lite", "vega" -> jsonWidget("chart", "vega-lite", body, start, end,
                        ContentRouterImpl.this::validateVegaLite);
                case "table+json" -> jsonWidget("table", "table", body, start, end,
                        ContentRouterImpl.this::validateTable, ContentRouterImpl.this::normalizeTable);
                case "cards+json" -> jsonWidget("cards", "cards", body, start, end,
                        ContentRouterImpl.this::validateCards);
                default -> widget("code", "code", Map.of("lang", marker, "source", body), start, end);
            };
        }

        private WidgetView jsonWidget(String type, String renderer, String body, int start, int end,
                                      java.util.function.Predicate<Map<String, Object>> validator) {
            return jsonWidget(type, renderer, body, start, end, validator, p -> p);
        }

        private WidgetView jsonWidget(String type, String renderer, String body, int start, int end,
                                      java.util.function.Predicate<Map<String, Object>> validator,
                                      java.util.function.UnaryOperator<Map<String, Object>> normalizer) {
            try {
                @SuppressWarnings("unchecked")
                Map<String, Object> payload = mapper.readValue(body, Map.class);
                if (validator.test(payload)) {
                    return widget(type, renderer, normalizer.apply(payload), start, end);
                }
            } catch (Exception ignored) {
                // сломанный JSON → fallback
            }
            return widget("code", "code", Map.of("lang", type, "source", body), start, end);
        }

        private WidgetView parsePipeTable(String block, int start, int end) {
            String[] lines = block.strip().split("\\n");
            if (lines.length < 2 || !lines[1].matches("^\\|[\\s:|-]+\\|$")) {
                return null;
            }
            List<String> columns = splitRow(lines[0]);
            List<List<String>> rows = new ArrayList<>();
            for (int i = 2; i < lines.length; i++) {
                rows.add(splitRow(lines[i]));
            }
            return widget("table", "table", Map.of("columns", columns, "rows", rows), start, end);
        }

        private List<String> splitRow(String line) {
            String trimmed = line.strip();
            trimmed = trimmed.substring(1, trimmed.length() - 1);
            List<String> cells = new ArrayList<>();
            for (String cell : trimmed.split("\\|")) {
                cells.add(cell.strip());
            }
            return cells;
        }

        private WidgetView widget(String type, String renderer, Object payload, int start, int end) {
            return new WidgetView("w" + (++widgetCounter), type, renderer, payload,
                    new WidgetView.Anchor(start, end));
        }
    }

    private boolean validateVegaLite(Map<String, Object> spec) {
        // Безопасность §5.4: данные только inline. Любой ключ url (data.url, datasets[], а также
        // nested layer/facet/concat/spec) — это внешний data-URL и exfiltration; проверяем рекурсивно,
        // а не только data верхнего уровня: иначе вложенный url обходил контроль и vega-loader делал fetch.
        if (containsUrl(spec)) {
            return false;
        }
        return spec.containsKey("$schema") || spec.containsKey("mark") || spec.containsKey("layer")
                || spec.containsKey("data");
    }

    private static boolean containsUrl(Object node) {
        if (node instanceof Map<?, ?> map) {
            if (map.containsKey("url")) {
                return true;
            }
            for (Object value : map.values()) {
                if (containsUrl(value)) {
                    return true;
                }
            }
        } else if (node instanceof List<?> list) {
            for (Object item : list) {
                if (containsUrl(item)) {
                    return true;
                }
            }
        }
        return false;
    }

    private boolean validateTable(Map<String, Object> payload) {
        return payload.get("columns") instanceof List<?> cols && !cols.isEmpty()
                && payload.get("rows") instanceof List<?>;
    }

    /** Модель иногда отдаёт columns объектами {header: ...} — приводим к строкам. */
    private Map<String, Object> normalizeTable(Map<String, Object> payload) {
        List<?> cols = (List<?>) payload.get("columns");
        List<String> normalized = new ArrayList<>();
        for (Object col : cols) {
            if (col instanceof Map<?, ?> m) {
                Object label = m.get("header") != null ? m.get("header")
                        : m.get("title") != null ? m.get("title")
                        : m.get("label") != null ? m.get("label") : m.get("name");
                normalized.add(String.valueOf(label != null ? label : col));
            } else {
                normalized.add(String.valueOf(col));
            }
        }
        Map<String, Object> result = new java.util.HashMap<>(payload);
        result.put("columns", normalized);
        return result;
    }

    private boolean validateCards(Map<String, Object> payload) {
        return payload.get("items") instanceof List<?>;
    }
}
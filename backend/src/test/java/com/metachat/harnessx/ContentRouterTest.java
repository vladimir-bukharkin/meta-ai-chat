package com.metachat.harnessx;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.metachat.harnessx.api.WidgetView;
import com.metachat.harnessx.internal.ContentRouterImpl;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

class ContentRouterTest {

    private final ContentRouterImpl router = new ContentRouterImpl(new ObjectMapper());

    @Test
    void extractsMermaidDiagram() {
        var session = router.newSession();
        String text = "Вот схема:\n```mermaid\nflowchart LR\n  A --> B\n```\nГотово.";
        List<WidgetView> widgets = session.onText(text);
        assertThat(widgets).hasSize(1);
        WidgetView w = widgets.get(0);
        assertThat(w.type()).isEqualTo("diagram");
        assertThat(w.renderer()).isEqualTo("mermaid");
        assertThat(w.payload()).isEqualTo("flowchart LR\n  A --> B");
        assertThat(w.anchor().start()).isEqualTo(text.indexOf("```mermaid"));
        assertThat(w.anchor().end()).isEqualTo(text.indexOf("```", text.indexOf("```mermaid") + 3) + 3);
    }

    @Test
    void extractsTableAndCards() {
        var session = router.newSession();
        String text = "```table+json\n{\"columns\":[\"A\",\"B\"],\"rows\":[[\"1\",\"2\"]]}\n```\n"
                + "```cards+json\n{\"title\":\"Риски\",\"items\":[{\"title\":\"R1\",\"text\":\"...\"}]}\n```";
        List<WidgetView> widgets = session.onText(text);
        assertThat(widgets).extracting(WidgetView::type).containsExactly("table", "cards");
    }

    @Test
    @SuppressWarnings("unchecked")
    void invalidJsonFallsBackToCode() {
        var session = router.newSession();
        List<WidgetView> widgets = session.onText("```table+json\n{сломанный json}\n```");
        assertThat(widgets).hasSize(1);
        assertThat(widgets.get(0).type()).isEqualTo("code");
        assertThat((Map<String, Object>) widgets.get(0).payload()).containsEntry("lang", "table");
    }

    @Test
    void vegaLiteExternalDataRejected() {
        var session = router.newSession();
        String spec = "{\"data\":{\"url\":\"https://evil.example/data.json\"},\"mark\":\"bar\"}";
        List<WidgetView> widgets = session.onText("```vega-lite\n" + spec + "\n```");
        assertThat(widgets.get(0).type()).isEqualTo("code"); // fallback, не chart
    }

    @Test
    void vegaLiteNestedExternalDataRejected() {
        // url не на верхнем уровне: layer[]/datasets[] — тоже exfiltration, должны отклоняться рекурсивно.
        var session = router.newSession();
        String layered = "{\"layer\":[{\"data\":{\"url\":\"https://evil.example/x\"},\"mark\":\"bar\"}]}";
        assertThat(session.onText("```vega-lite\n" + layered + "\n```").get(0).type()).isEqualTo("code");

        var session2 = router.newSession();
        String datasets = "{\"datasets\":{\"t\":[{\"url\":\"https://evil.example/y\"}]},\"mark\":\"point\"}";
        assertThat(session2.onText("```vega-lite\n" + datasets + "\n```").get(0).type()).isEqualTo("code");
    }

    @Test
    void vegaLiteInlineDataAccepted() {
        var session = router.newSession();
        String spec = "{\"data\":{\"values\":[{\"a\":1}]},\"mark\":\"bar\"}";
        assertThat(session.onText("```vega-lite\n" + spec + "\n```").get(0).type()).isEqualTo("chart");
    }

    @Test
    void oversizedPayloadStaysText() {
        // §5.4: блок > 64 КБ не становится виджетом (остаётся текстом). Без guard'а размера — red.
        var session = router.newSession();
        String big = "x".repeat(65 * 1024);
        assertThat(session.onText("```mermaid\n" + big + "\n```")).isEmpty();
    }

    @Test
    @SuppressWarnings("unchecked")
    void genericCodeBlock() {
        var session = router.newSession();
        List<WidgetView> widgets = session.onText("```yaml\nserver:\n  port: 8080\n```");
        assertThat(widgets.get(0).type()).isEqualTo("code");
        assertThat((Map<String, Object>) widgets.get(0).payload()).containsEntry("lang", "yaml");
    }

    @Test
    void incrementalStreamingEmitsOnce() {
        var session = router.newSession();
        assertThat(session.onText("```mermaid\nflow")).isEmpty();
        assertThat(session.onText("chart LR\n  A --> B\n``")).isEmpty();
        List<WidgetView> widgets = session.onText("`\nхвост");
        assertThat(widgets).hasSize(1);
        assertThat(session.onText(" ещё текст")).isEmpty();
        assertThat(session.finish()).isEmpty();
    }

    @Test
    @SuppressWarnings("unchecked")
    void normalizesObjectColumns() {
        var session = router.newSession();
        String body = "{\"columns\":[{\"header\":\"A\"},{\"header\":\"B\"}],\"rows\":[[\"1\",\"2\"]]}";
        List<WidgetView> widgets = session.onText("```table+json\n" + body + "\n```");
        assertThat(widgets.get(0).type()).isEqualTo("table");
        Map<String, Object> payload = (Map<String, Object>) widgets.get(0).payload();
        assertThat((List<String>) payload.get("columns")).containsExactly("A", "B");
    }

    @Test
    void pipeTableHeuristic() {
        var session = router.newSession();
        String text = "Сравнение:\n| A | B |\n|---|---|\n| 1 | 2 |\nКонец.";
        session.onText(text);
        List<WidgetView> widgets = session.finish();
        assertThat(widgets).hasSize(1);
        assertThat(widgets.get(0).type()).isEqualTo("table");
    }
}
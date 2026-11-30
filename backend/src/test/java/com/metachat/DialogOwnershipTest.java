package com.metachat;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.metachat.artifact.api.Artifacts;
import com.metachat.shared.DialogId;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.http.HttpMethod;

import java.nio.charset.StandardCharsets;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/** IDOR: чужой диалог недоступен (§7.2). Dev-профиль: mock-auth, H2. */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class DialogOwnershipTest {

    @LocalServerPort
    private int port;

    private TestHttp http;
    private final ObjectMapper mapper = new ObjectMapper();

    @Autowired
    private Artifacts artifacts;

    @BeforeEach
    void setUp() {
        http = new TestHttp(port);
    }

    @Test
    void dialogOwnedByCreatorOnly() throws Exception {
        TestHttp.Response created = http.post("/api/dialogs", "dev-architect", "{\"title\":\"Мой диалог\"}");
        assertThat(created.status()).isEqualTo(200);
        String id = String.valueOf(mapper.readValue(created.body(), Map.class).get("id"));

        assertThat(http.get("/api/dialogs/" + id, "dev-architect").status()).isEqualTo(200);
        assertThat(http.get("/api/dialogs/" + id, "dev-admin").status()).isEqualTo(403);
        assertThat(http.get("/api/dialogs/" + id, null).status()).isNotEqualTo(200);

        assertThat(http.exchange(HttpMethod.DELETE, "/api/dialogs/" + id, "dev-admin", null).status())
                .isEqualTo(403);
    }

    @Test
    void artifactDownloadOwnedByCreatorOnly() throws Exception {
        TestHttp.Response created = http.post("/api/dialogs", "dev-architect", "{\"title\":\"Артефакты\"}");
        String dialogId = String.valueOf(mapper.readValue(created.body(), Map.class).get("id"));
        Artifacts.ArtifactView view = artifacts.store(new DialogId(dialogId), "spec.md",
                "text/plain", "содержимое".getBytes(StandardCharsets.UTF_8));

        // Скачивание чужого артефакта запрещено (IDOR): без guard'а владения в контроллере — red.
        assertThat(http.get("/api/artifacts/" + view.id() + "/download", "dev-architect").status())
                .isEqualTo(200);
        assertThat(http.get("/api/artifacts/" + view.id() + "/download", "dev-admin").status())
                .isEqualTo(403);
    }
}
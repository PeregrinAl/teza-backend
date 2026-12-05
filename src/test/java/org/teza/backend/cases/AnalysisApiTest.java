package org.teza.backend.cases;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.test.context.support.WithAnonymousUser;
import org.springframework.security.test.context.support.WithMockUser;
import org.springframework.test.web.servlet.MockMvc;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

@SpringBootTest(properties = {"teza.editor.password=integration-test-password", "POSTGRES_PASSWORD=test-not-used"})
@AutoConfigureMockMvc
@Testcontainers
@WithMockUser(username = "editor", roles = "EDITOR")
class AnalysisApiTest {
    @Container @ServiceConnection
    static final PostgreSQLContainer<?> POSTGRES = new PostgreSQLContainer<>(
            System.getProperty("teza.test.postgres-image", "postgres:16-alpine"));
    @Autowired MockMvc mvc;
    @Autowired ObjectMapper json;
    @Autowired QuestionRepository questions;
    @Autowired AnalysisRepository analyses;
    @Autowired AnalysisService service;
    @Autowired JdbcTemplate sql;
    UUID questionId;

    @BeforeEach
    void setup() {
        analyses.deleteAllInBatch();
        questions.deleteAllInBatch();
        questionId = questions.saveAndFlush(new Question("Учебный вопрос", "", QuestionType.PRACTICAL, "editor")).response().id();
    }

    String listPath() { return "/api/v1/questions/" + questionId + "/analyses"; }
    Map<String, Object> body() {
        return new HashMap<>(Map.of("title", "Учебный разбор", "text", "\nПосылка 🧪\r\nВывод.\n",
                "sourceType", "synthetic", "preparationNote", "Синтетический учебный текст редактора.",
                "preparedTextConfirmed", true));
    }
    JsonNode create() throws Exception {
        return json.readTree(mvc.perform(post(listPath()).with(csrf()).contentType(MediaType.APPLICATION_JSON)
                .content(json.writeValueAsString(body()))).andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString());
    }

    @Test
    void roundTripPreservesExactTextAndListExcludesIt() throws Exception {
        JsonNode created = create();
        String path = listPath() + "/" + created.get("id").asText();
        mvc.perform(get(path)).andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("draft"))
                .andExpect(jsonPath("$.createdBy").value("editor"))
                .andExpect(jsonPath("$.source.text").value(body().get("text")))
                .andExpect(jsonPath("$.source.version").value(1))
                .andExpect(jsonPath("$.source.expired").value(false));
        assertThat(created.path("source").path("id").asText()).isNotBlank();
        String list = mvc.perform(get(listPath() + "?size=1")).andExpect(status().isOk())
                .andExpect(jsonPath("$.totalElements").value(1))
                .andExpect(jsonPath("$.items[0].sourceType").value("synthetic"))
                .andReturn().getResponse().getContentAsString();
        assertThat(list).doesNotContain("Посылка", "sourceText", "preparationNote", "\"text\"");
    }

    @Test
    void privateCasesAreScopedToOwnerAndQuestion() throws Exception {
        String id = create().get("id").asText();
        mvc.perform(get(listPath()).with(user("other").roles("EDITOR")))
                .andExpect(jsonPath("$.totalElements").value(0));
        mvc.perform(get(listPath() + "/" + id).with(user("other").roles("EDITOR")))
                .andExpect(status().isNotFound());
        mvc.perform(get("/api/v1/questions/" + UUID.randomUUID() + "/analyses/" + id))
                .andExpect(status().isNotFound());
        mvc.perform(post("/api/v1/questions/" + UUID.randomUUID() + "/analyses").with(csrf())
                .contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(body())))
                .andExpect(status().isNotFound());
    }

    @Test @WithAnonymousUser
    void anonymousCannotListOrRead() throws Exception {
        mvc.perform(get(listPath())).andExpect(status().isUnauthorized());
        mvc.perform(get(listPath() + "/" + UUID.randomUUID())).andExpect(status().isUnauthorized());
    }

    @Test
    void missingCsrfCannotWrite() throws Exception {
        mvc.perform(post(listPath()).contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(body())))
                .andExpect(status().isForbidden());
        assertThat(analyses.count()).isZero();
    }

    @Test
    void invalidInputsNeverPersistOrEchoPrivateText() throws Exception {
        for (var change : Map.<String, Object>of("title", " ", "text", " ", "sourceType", "unknown",
                "preparationNote", " ", "preparedTextConfirmed", false).entrySet()) {
            var input = body(); input.put(change.getKey(), change.getValue());
            reject(input);
        }
        for (String field : new String[]{"title", "text", "sourceType", "preparationNote", "preparedTextConfirmed"}) {
            var missing = body(); missing.remove(field); reject(missing);
        }
        for (var limit : Map.of("title", 301, "text", 20001, "preparationNote", 1001).entrySet()) {
            var input = body(); input.put(limit.getKey(), "private-marker-" + "a".repeat(limit.getValue())); reject(input);
            input.put(limit.getKey(), "private-marker-\0"); reject(input);
        }
        assertThat(analyses.count()).isZero();
    }

    void reject(Map<String, Object> input) throws Exception {
        String response = mvc.perform(post(listPath()).with(csrf()).contentType(MediaType.APPLICATION_JSON)
                .content(json.writeValueAsString(input))).andExpect(status().isBadRequest())
                .andReturn().getResponse().getContentAsString();
        assertThat(response).doesNotContain("private-marker-", "Посылка");
    }

    @Test
    void validatesPaginationAndSeparatesPages() throws Exception {
        create(); create();
        var first = json.readTree(mvc.perform(get(listPath() + "?size=1")).andExpect(status().isOk())
                .andExpect(jsonPath("$.totalPages").value(2)).andReturn().getResponse().getContentAsString());
        var second = json.readTree(mvc.perform(get(listPath() + "?size=1&page=1")).andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString());
        assertThat(first.path("items").get(0).path("id")).isNotEqualTo(second.path("items").get(0).path("id"));
        for (String query : new String[]{"page=-1", "size=0", "size=51", "size=no"})
            mvc.perform(get(listPath() + "?" + query)).andExpect(status().isBadRequest());
    }

    @Test
    void expiredTextIsUnavailableBeforeCleanupAndPhysicallyPurgedAfterwards() throws Exception {
        UUID id = UUID.fromString(create().path("id").asText());
        sql.update("update analysis_cases set source_expires_at = now() - interval '1 second' where id = ?", id);
        mvc.perform(get(listPath() + "/" + id)).andExpect(status().isOk())
                .andExpect(jsonPath("$.source.expired").value(true))
                .andExpect(jsonPath("$.source.text").isEmpty());
        service.purgeExpiredText();
        assertThat(sql.queryForObject("select source_text from analysis_cases where id = ?", String.class, id)).isNull();
        assertThat(analyses.count()).isEqualTo(1);
    }
}

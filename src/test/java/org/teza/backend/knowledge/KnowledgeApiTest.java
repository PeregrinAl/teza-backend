package org.teza.backend.knowledge;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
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
import org.springframework.security.test.context.support.WithMockUser;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

@SpringBootTest(properties = {"teza.editor.password=integration-test-password", "POSTGRES_PASSWORD=test"})
@AutoConfigureMockMvc @Testcontainers @WithMockUser(username = "editor", roles = "EDITOR")
class KnowledgeApiTest {
    @Container @ServiceConnection static PostgreSQLContainer<?> database = new PostgreSQLContainer<>(
            System.getProperty("teza.test.postgres-image", "postgres:16-alpine"));
    @Autowired MockMvc mvc; @Autowired ObjectMapper json; @Autowired JdbcTemplate db;
    final String base = "/api/v1/knowledge";
    @BeforeEach void clear() { db.update("delete from analysis_cases"); db.update("delete from questions"); }
    JsonNode call(MockHttpServletRequestBuilder req, Object body) throws Exception {
        return json.readTree(mvc.perform(req.with(csrf()).contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(body)))
                .andExpect(status().is2xxSuccessful()).andReturn().getResponse().getContentAsString());
    }
    JsonNode create(String title) throws Exception { return call(post(base + "/maps"), Map.of("questionTitle", title)); }
    String path(JsonNode m) { return base + "/maps/" + m.path("id").asText(); }
    String pub(JsonNode m) { return base + "/public/questions/" + m.path("questionId").asText(); }
    JsonNode visibility(JsonNode m, String v) throws Exception { return call(patch(path(m) + "/visibility"), Map.of("version", m.path("version").asLong(), "visibility", v)); }
    JsonNode argument(JsonNode m, String text) throws Exception { return call(post(path(m) + "/arguments"), Map.of("version", m.path("version").asLong(), "conclusion", text, "premises", "Основание", "conditions", "При условии")); }
    @Test void privateDefaultRoundTripAndPublicProjection() throws Exception {
        JsonNode m = argument(create("Приватный маркер"), "Закрытый довод");
        assertThat(m.path("visibility").asText()).isEqualTo("private");
        mvc.perform(get(base + "/public/questions").with(anonymous())).andExpect(content().json("[]"));
        mvc.perform(get(pub(m)).with(anonymous())).andExpect(status().isNotFound());
        mvc.perform(get(path(m))).andExpect(jsonPath("$.arguments[0].conclusion").value("Закрытый довод"));
        m = visibility(m, "public");
        String body = mvc.perform(get(pub(m)).with(anonymous())).andExpect(status().isOk())
                .andExpect(header().string("Cache-Control", "no-store")).andExpect(jsonPath("$.arguments[0].origin").value("manual"))
                .andReturn().getResponse().getContentAsString();
        assertThat(body).doesNotContain(m.path("id").asText(), "createdBy", "source", "editor", "version", "visibility");
        visibility(m, "private");
        mvc.perform(get(pub(m)).with(anonymous())).andExpect(status().isNotFound());
        mvc.perform(get(base + "/public/questions?q=Приватный").with(anonymous())).andExpect(content().json("[]"));
    }
    @Test void aggregatesOnlyPublicContributionsOfDifferentOwners() throws Exception {
        JsonNode first = visibility(argument(create("Общий вопрос"), "Первый довод"), "public");
        JsonNode second = call(post(base + "/maps").with(user("other").roles("EDITOR")), Map.of("questionTitle", "Общий вопрос", "questionId", first.path("questionId").asText()));
        second = call(post(path(second) + "/arguments").with(user("other").roles("EDITOR")), Map.of("version", 0, "conclusion", "Чужой вклад", "premises", "", "conditions", ""));
        mvc.perform(get(pub(first))).andExpect(jsonPath("$.arguments.length()").value(1));
        second = call(patch(path(second) + "/visibility").with(user("other").roles("EDITOR")), Map.of("version", 1, "visibility", "public"));
        mvc.perform(get(pub(first)).with(anonymous())).andExpect(jsonPath("$.arguments.length()").value(2));
        visibility(first, "private");
        mvc.perform(get(pub(second)).with(anonymous())).andExpect(jsonPath("$.arguments.length()").value(1)).andExpect(jsonPath("$.arguments[0].conclusion").value("Чужой вклад"));
        mvc.perform(get(base + "/public/questions")).andExpect(jsonPath("$[0].argumentCount").value(1));
    }
    @Test void foreignReadsWritesAndPrivateQuestionAttachmentAreRejected() throws Exception {
        JsonNode m = argument(create("Секретный вопрос"), "Не раскрывать");
        mvc.perform(get(path(m)).with(user("other").roles("EDITOR"))).andExpect(status().isNotFound());
        mvc.perform(post(base + "/maps").with(user("other").roles("EDITOR")).with(csrf()).contentType(MediaType.APPLICATION_JSON)
                .content(json.writeValueAsString(Map.of("questionTitle", "Попытка", "questionId", m.path("questionId").asText())))).andExpect(status().isNotFound());
        for (String v : new String[]{"private", "public"}) {
            if (v.equals("public")) m = visibility(m, "public");
            mvc.perform(patch(path(m) + "/visibility").with(user("other").roles("EDITOR")).with(csrf()).contentType(MediaType.APPLICATION_JSON)
                    .content("{\"version\":0,\"visibility\":\"public\"}")).andExpect(status().isNotFound());
            mvc.perform(delete(path(m) + "/arguments/" + m.path("arguments").get(0).path("id").asText()).param("version", m.path("version").asText())
                    .with(user("other").roles("EDITOR")).with(csrf())).andExpect(status().isNotFound());
        }
        mvc.perform(get(base + "/maps").with(user("other").roles("EDITOR"))).andExpect(content().json("[]"));
        mvc.perform(get(path(m)).with(anonymous())).andExpect(status().isUnauthorized());
        mvc.perform(get("/api/v1/questions/" + m.path("questionId").asText()).with(user("other").roles("EDITOR"))).andExpect(status().isNotFound());
    }
    @Test void crudRelationsAndStaleVersion() throws Exception {
        JsonNode m = argument(argument(create("Связи"), "Первый"), "Второй");
        String a = m.path("arguments").get(0).path("id").asText(), b = m.path("arguments").get(1).path("id").asText();
        m = call(post(path(m) + "/relations"), Map.of("version", 2, "fromId", a, "toId", b, "type", "undercuts"));
        mvc.perform(post(path(m) + "/arguments").with(csrf()).contentType(MediaType.APPLICATION_JSON)
                .content("{\"version\":0,\"conclusion\":\"Старое\",\"premises\":\"\",\"conditions\":\"\"}")).andExpect(status().isConflict());
        m = call(patch(path(m) + "/arguments/" + a), Map.of("version", 3, "conclusion", "Изменён", "premises", "", "conditions", ""));
        assertThat(m.path("arguments").toString()).contains("Изменён");
        m = call(delete(path(m) + "/relations/" + m.path("relations").get(0).path("id").asText()).param("version", "4"), Map.of());
        assertThat(m.path("relations").size()).isZero();
        m = call(post(path(m) + "/relations"), Map.of("version", 5, "fromId", a, "toId", b, "type", "rebuts"));
        m = call(delete(path(m) + "/arguments/" + a).param("version", "6"), Map.of());
        assertThat(m.path("arguments").size()).isEqualTo(1); assertThat(m.path("relations").size()).isZero();
        assertThat(db.queryForObject("select count(*) from argument_relations", Integer.class)).isZero();
    }
    @Test void relationsCannotCrossMapsAndCsrfRemainsRequired() throws Exception {
        JsonNode m = argument(create("Первая"), "Один"), other = argument(create("Вторая"), "Два");
        String a = m.path("arguments").get(0).path("id").asText(), b = other.path("arguments").get(0).path("id").asText();
        for (String to : new String[]{a, b}) mvc.perform(post(path(m) + "/relations").with(csrf()).contentType(MediaType.APPLICATION_JSON)
                .content(json.writeValueAsString(Map.of("version", 1, "fromId", a, "toId", to, "type", "supports")))).andExpect(status().isBadRequest());
        mvc.perform(patch(path(m) + "/visibility").contentType(MediaType.APPLICATION_JSON).content("{\"version\":1,\"visibility\":\"public\"}")).andExpect(status().isForbidden());
    }
    @Test void emptyPublicMapAndLiteralSearchAndValidation() throws Exception {
        JsonNode m = visibility(create("Вопрос 100%"), "public");
        mvc.perform(get(base + "/public/questions").param("q", "%").with(anonymous())).andExpect(jsonPath("$[0].argumentCount").value(0));
        mvc.perform(get(base + "/public/questions").param("q", "_").with(anonymous())).andExpect(content().json("[]"));
        mvc.perform(get(pub(m)).with(anonymous())).andExpect(jsonPath("$.arguments.length()").value(0));
        mvc.perform(get(base + "/public/questions?page=-1").with(anonymous())).andExpect(status().isBadRequest());
        for (String text : new String[]{" ", "private-marker-" + "x".repeat(2000), "private-marker-\0"}) {
            String result = mvc.perform(post(path(m) + "/arguments").with(csrf()).contentType(MediaType.APPLICATION_JSON)
                    .content(json.writeValueAsString(Map.of("version", 1, "conclusion", text, "premises", "", "conditions", ""))))
                    .andExpect(status().isBadRequest()).andReturn().getResponse().getContentAsString();
            assertThat(result).doesNotContain("private-marker");
        }
    }
    @Test void legacySourceRemainsPrivateAndExpiryDoesNotDeleteGraph() throws Exception {
        JsonNode q = call(post("/api/v1/questions"), Map.of("title", "Старый вопрос", "type", "practical"));
        String legacy = "/api/v1/questions/" + q.path("id").asText() + "/analyses";
        JsonNode source = call(post(legacy), Map.of("title", "Старый разбор", "text", "\nТочный текст 🧪\n", "sourceType", "synthetic", "preparationNote", "Учебный", "preparedTextConfirmed", true));
        JsonNode m = json.readTree(mvc.perform(get(base + "/maps/" + source.path("id").asText())).andExpect(status().isOk()).andReturn().getResponse().getContentAsString());
        assertThat(m.path("visibility").asText()).isEqualTo("private");
        m = visibility(argument(m, "Долговечный довод"), "public");
        mvc.perform(get(pub(m)).with(anonymous())).andExpect(jsonPath("$.arguments.length()").value(1));
        mvc.perform(get(legacy + "/" + m.path("id").asText())).andExpect(jsonPath("$.source.text").value("\nТочный текст 🧪\n"));
        db.update("update analysis_cases set source_expires_at=now()-interval '1 second',source_text=null where id=?", UUID.fromString(m.path("id").asText()));
        mvc.perform(get(path(m))).andExpect(jsonPath("$.arguments.length()").value(1));
        mvc.perform(get(legacy + "/" + m.path("id").asText())).andExpect(jsonPath("$.source.expired").value(true));
    }
    @Test void migrationFromV2PreservesExistingRowsAndDefaultsToPrivate() throws Exception {
        var flyway = org.flywaydb.core.Flyway.configure().dataSource(database.getJdbcUrl(), database.getUsername(), database.getPassword())
                .schemas("upgrade_test").defaultSchema("upgrade_test").target("2").load();
        flyway.migrate();
        UUID q = UUID.randomUUID(), c = UUID.randomUUID(), source = UUID.randomUUID();
        db.update("insert into upgrade_test.questions(id,title,description,question_type,created_by,created_at,updated_at,version) values(?,'Старый вопрос','','PRACTICAL','editor',now(),now(),7)", q);
        db.update("insert into upgrade_test.analysis_cases(id,question_id,title,status,created_by,created_at,source_id,source_type,source_text,preparation_note,source_version,source_expires_at) values(?,?,'Старый разбор','draft','editor',now(),?,'SYNTHETIC','Точный текст','Учебный',1,now()+interval '30 days')", c,q,source);
        var before = db.queryForMap("select id,question_id,title,status,created_by,created_at,source_id,source_type,source_text,preparation_note,source_version,source_expires_at from upgrade_test.analysis_cases where id=?", c);
        org.flywaydb.core.Flyway.configure().dataSource(database.getJdbcUrl(), database.getUsername(), database.getPassword())
                .schemas("upgrade_test").defaultSchema("upgrade_test").load().migrate();
        var after = db.queryForMap("select id,question_id,title,status,created_by,created_at,source_id,source_type,source_text,preparation_note,source_version,source_expires_at from upgrade_test.analysis_cases where id=?", c);
        assertThat(after).isEqualTo(before);
        assertThat(db.queryForObject("select visibility from upgrade_test.analysis_cases where id=?", String.class,c)).isEqualTo("private");
        assertThat(db.queryForObject("select version from upgrade_test.questions where id=?", Long.class,q)).isEqualTo(7);
    }

}

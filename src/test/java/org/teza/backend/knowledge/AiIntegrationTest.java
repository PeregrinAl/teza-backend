package org.teza.backend.knowledge;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.*;
import java.util.*;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.validation.Validator;
import org.junit.jupiter.api.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.security.test.context.support.WithMockUser;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.*;

@SpringBootTest(properties={"teza.editor.password=integration-test-password","POSTGRES_PASSWORD=test"})
@Testcontainers @AutoConfigureMockMvc @WithMockUser(username="editor",roles="EDITOR")
class AiIntegrationTest {
    @Container @ServiceConnection static PostgreSQLContainer<?> database=new PostgreSQLContainer<>(System.getProperty("teza.test.postgres-image","postgres:16-alpine"));
    @Autowired KnowledgeService knowledge; @Autowired AiJobService jobs; @Autowired SimilarityService similarity;
    @Autowired JdbcTemplate db; @Autowired Validator validator; @Autowired ObjectMapper json; @Autowired MockMvc mvc;
    @MockitoBean AiProvider ai;
    @BeforeEach void setup() {
        db.update("delete from analysis_cases");db.update("delete from questions");
        when(ai.model()).thenReturn("configured-llm");when(ai.embeddingModel()).thenReturn("configured-embedding");
        when(ai.embed(any())).thenAnswer(call->((List<?>)call.getArgument(0)).stream().map(t->new double[]{1,0,0}).toList());
    }
    KnowledgeDtos.MapView map(String title) { return knowledge.create(new KnowledgeDtos.CreateMap(title,null),"editor"); }
    KnowledgeDtos.MapView manual(KnowledgeDtos.MapView m) {return knowledge.saveArgument(m.id(),"editor",null,new KnowledgeDtos.ArgumentChange(m.version(),"Ручной довод","Основание","Условие"));}
    AiDtos.Proposal proposal() {return new AiDtos.Proposal(List.of(new AiDtos.ProposedArgument("Довод AI","Посылка",""),new AiDtos.ProposedArgument("Контраргумент","Другое основание","")),List.of(new AiDtos.ProposedRelation(1,0,"rebuts")));}
    AiDtos.Job waitFor(AiDtos.Job job) throws Exception {
        for(int i=0;i<200;i++) {
            var current=jobs.job(job.mapId(),"editor",job.id());
            if(!Set.of("queued","running").contains(current.status())) return current;
            Thread.sleep(25);
        }
        throw new AssertionError("Job did not complete");
    }
    @Test void generatedAndExtractedGraphsAppendAtomicallyWithProvenanceAndPrivateJobAccess() throws Exception {
        var m=manual(map("Синтетический вопрос"));when(ai.propose(any(),any())).thenReturn(proposal());
        // Mockito any() does not match the null prepared-text generation input.
        when(ai.propose(any(),isNull())).thenReturn(proposal());
        var generated=waitFor(jobs.start(m.id(),"editor",new AiDtos.Start(m.version(),"generate",null,null,null,null)));
        assertThat(generated.status()).isEqualTo("succeeded");
        m=knowledge.map(m.id(),"editor");assertThat(m.arguments()).hasSize(3);assertThat(m.relations()).hasSize(1);
        assertThat(m.arguments().stream().map(KnowledgeDtos.ArgumentView::origin)).contains("manual","ai");
        var extracted=waitFor(jobs.start(m.id(),"editor",new AiDtos.Start(m.version(),"extract","Подготовленный синтетический пример",org.teza.backend.cases.SourceType.SYNTHETIC,"Учебный пример",true)));
        assertThat(extracted.status()).isEqualTo("succeeded");
        assertThat(db.queryForObject("select count(*) from arguments where origin='social' and extraction_method='ai'",Integer.class)).isEqualTo(2);
        mvc.perform(get("/api/v1/knowledge/maps/"+m.id()+"/ai-jobs/"+extracted.id()).with(user("other").roles("EDITOR"))).andExpect(status().isNotFound());
        mvc.perform(post("/api/v1/knowledge/maps/"+m.id()+"/ai-jobs").contentType("application/json").content("{}")).andExpect(status().isForbidden());
        assertThat(db.queryForList("select * from ai_jobs").toString()).doesNotContain("Подготовленный синтетический пример");
    }
    @Test void invalidResponseFailureAndConcurrentEditPreserveManualGraph() throws Exception {
        var m=manual(map("Ошибки AI"));
        var invalid=new AiDtos.Proposal(proposal().arguments(),List.of(new AiDtos.ProposedRelation(0,9,"rebuts")));
        assertThatThrownBy(()->NovitaClient.validate(invalid,validator)).isInstanceOf(IllegalArgumentException.class);
        when(ai.propose(any(),isNull())).thenReturn(invalid);
        assertThat(waitFor(jobs.start(m.id(),"editor",new AiDtos.Start(m.version(),"generate",null,null,null,null))).status()).isEqualTo("failed");
        assertThat(knowledge.map(m.id(),"editor")).isEqualTo(m);
        when(ai.propose(any(),isNull())).thenThrow(new IllegalStateException("Novita: HTTP 503"));
        assertThat(waitFor(jobs.start(m.id(),"editor",new AiDtos.Start(m.version(),"generate",null,null,null,null))).status()).isEqualTo("failed");
        assertThat(knowledge.map(m.id(),"editor")).isEqualTo(m);
        CountDownLatch entered=new CountDownLatch(1),release=new CountDownLatch(1);
        when(ai.propose(any(),isNull())).thenAnswer(call->{entered.countDown();release.await(5,TimeUnit.SECONDS);return proposal();});
        var job=jobs.start(m.id(),"editor",new AiDtos.Start(m.version(),"generate",null,null,null,null));
        assertThat(entered.await(5,TimeUnit.SECONDS)).isTrue();
        var changed=manual(m);release.countDown();assertThat(waitFor(job).status()).isEqualTo("failed");
        assertThat(knowledge.map(m.id(),"editor")).isEqualTo(changed);
        assertThatThrownBy(()->json.readValue("not JSON",AiDtos.Proposal.class)).isInstanceOf(Exception.class);
    }
    @Test void cachedPublicSimilarityExcludesPrivateChangedDeletedAndOtherModels() throws Exception {
        var a=manual(map("Публичный первый"));var b=manual(map("Публичный второй"));var p=manual(map("Секретный вопрос"));
        a=knowledge.visibility(a.id(),"editor",new KnowledgeDtos.VisibilityChange(a.version(),"public"));
        b=knowledge.visibility(b.id(),"editor",new KnowledgeDtos.VisibilityChange(b.version(),"public"));
        similarity.update(p.id(),"editor");similarity.update(a.id(),"editor");similarity.update(b.id(),"editor");
        UUID aid=a.arguments().getFirst().id(),bid=b.arguments().getFirst().id();
        assertThat(similarity.similar(aid)).hasSize(1);assertThat(similarity.similar(p.arguments().getFirst().id())).isEmpty();
        similarity.update(a.id(),"editor");verify(ai,times(3)).embed(any());
        mvc.perform(get("/api/v1/knowledge/public/arguments/"+aid+"/similar").with(anonymous())).andExpect(status().isOk()).andExpect(jsonPath("$[0].questionId").value(b.questionId().toString()));
        db.update("update argument_embeddings set model='other-model' where argument_id=?",bid);assertThat(similarity.similar(aid)).isEmpty();
        similarity.update(b.id(),"editor");assertThat(similarity.similar(aid)).hasSize(1);
        b=knowledge.visibility(b.id(),"editor",new KnowledgeDtos.VisibilityChange(b.version(),"private"));assertThat(similarity.similar(aid)).isEmpty();
        b=knowledge.visibility(b.id(),"editor",new KnowledgeDtos.VisibilityChange(b.version(),"public"));similarity.update(b.id(),"editor");
        b=knowledge.saveArgument(b.id(),"editor",bid,new KnowledgeDtos.ArgumentChange(b.version(),"Изменённый довод","",""));assertThat(similarity.similar(aid)).isEmpty();
        similarity.update(b.id(),"editor");knowledge.deleteArgument(b.id(),"editor",bid,b.version());assertThat(similarity.similar(aid)).isEmpty();
    }
}

package org.teza.backend.knowledge;

import jakarta.annotation.PostConstruct;
import jakarta.annotation.PreDestroy;
import jakarta.validation.Validator;
import java.util.*;
import java.util.concurrent.*;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;

@Service
class AiJobService {
    private final JdbcTemplate db;
    private final KnowledgeService knowledge;
    private final SimilarityService similarity;
    private final AiProvider ai;
    private final Validator validator;
    private final ThreadPoolExecutor workers=new ThreadPoolExecutor(2,2,0,TimeUnit.SECONDS,
            new ArrayBlockingQueue<>(8),r->{var t=new Thread(r,"knowledge-ai");t.setDaemon(true);return t;},new ThreadPoolExecutor.AbortPolicy());
    AiJobService(JdbcTemplate db, KnowledgeService knowledge, SimilarityService similarity, AiProvider ai, Validator validator) {
        this.db=db;this.knowledge=knowledge;this.similarity=similarity;this.ai=ai;this.validator=validator;
    }
    @PostConstruct void recover() {
        db.update("update ai_jobs set status='failed',message='Приложение перезапущено; автоматического повтора нет.',updated_at=now() where status in ('queued','running')");
    }
    @PreDestroy void stop() { workers.shutdownNow(); }
    AiDtos.Job start(UUID mapId, String owner, AiDtos.Start input) {
        var snapshot=knowledge.map(mapId,owner);
        if(snapshot.version()!=input.version()) throw new ResponseStatusException(HttpStatus.CONFLICT,"Map changed; reload before editing");
        if(input.operation().equals("extract") && (input.text()==null || input.text().isBlank()
                || input.sourceType()==null || input.preparationNote()==null || input.preparationNote().isBlank()
                || !Boolean.TRUE.equals(input.preparedTextConfirmed())))
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST,"Подтвердите подготовку текста и укажите её основание.");
        try { ai.checkConfigured(); } catch(IllegalStateException e) { throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE,e.getMessage()); }
        UUID id=UUID.randomUUID();
        try {
            db.update("""
                insert into ai_jobs(id,case_id,operation,status,model,embedding_model,source_type,preparation_note)
                values(?,?,?,'queued',?,?,?,?)
                """,id,mapId,input.operation(),ai.model(),ai.embeddingModel(),
                    input.operation().equals("extract")?input.sourceType().value():null,
                    input.operation().equals("extract")?input.preparationNote():null);
        } catch(DuplicateKeyException e) { throw new ResponseStatusException(HttpStatus.CONFLICT,"В этой карте уже выполняется задание."); }
        try { workers.execute(()->run(id,mapId,owner,snapshot,input)); }
        catch(RejectedExecutionException e) { finish(id,"failed","Очередь заполнена. Повторите позже."); }
        return job(mapId,owner,id);
    }
    void autoUpdate(KnowledgeDtos.MapView map, String owner) {
        try { start(map.id(),owner,new AiDtos.Start(map.version(),"embeddings",null,null,null,null)); }
        catch(ResponseStatusException e) { /* Manual edits succeed even if AI is disabled or busy. */ }
    }
    private void run(UUID id,UUID mapId,String owner,KnowledgeDtos.MapView snapshot,AiDtos.Start input) {
        try {
            db.update("update ai_jobs set status='running',updated_at=now() where id=?",id);
            if(!input.operation().equals("embeddings")) {
                var proposal=ai.propose(snapshot.questionTitle(),input.operation().equals("extract")?input.text():null);
                NovitaClient.validate(proposal,validator);
                knowledge.applyProposal(mapId,owner,snapshot.version(),proposal,input.operation().equals("extract"));
            }
        } catch(ResponseStatusException e) {
            finish(id,"failed",e.getStatusCode().value()==409?"Карта изменилась во время обработки. Граф не добавлен; перечитайте карту.":"Карта недоступна. Граф не добавлен.");return;
        } catch(Exception e) { finish(id,"failed",safeError(e));return; }
        // Graph is already committed. Embedding failure must not claim that it was rolled back.
        try {
            String message=similarity.update(mapId,owner);
            finish(id,"succeeded",(input.operation().equals("embeddings")?"":"Доводы сохранены. ")+message);
        } catch(Exception e) {
            finish(id,input.operation().equals("embeddings")?"failed":"succeeded",
                    (input.operation().equals("embeddings")?"":"Доводы сохранены, но похожесть не обновлена. ")+safeError(e));
        }
    }
    private String safeError(Exception e) {
        // Only adapter-owned constant errors are safe; never persist arbitrary exception messages.
        return e instanceof IllegalStateException && e.getMessage()!=null &&
                (e.getMessage().startsWith("Novita") || e.getMessage().startsWith("Не удалось получить") || e.getMessage().startsWith("Задание прервано"))
                ?e.getMessage():"Некорректный ответ или ошибка обработки. Автоматического повтора нет.";
    }
    private void finish(UUID id,String status,String message) {
        db.update("update ai_jobs set status=?,message=?,updated_at=now() where id=?",status,message,id);
    }
    List<AiDtos.Job> latest(UUID mapId,String owner) { knowledge.map(mapId,owner);return jobs(mapId,owner,null); }
    AiDtos.Job job(UUID mapId,String owner,UUID id) {
        var list=jobs(mapId,owner,id);
        if(list.isEmpty()) throw new ResponseStatusException(HttpStatus.NOT_FOUND,"Job not found");
        return list.getFirst();
    }
    private List<AiDtos.Job> jobs(UUID mapId,String owner,UUID id) {
        return db.query("""
            select j.* from ai_jobs j join analysis_cases c on c.id=j.case_id
            where c.id=? and c.created_by=?
            """+(id==null?" order by j.created_at desc,j.id desc limit 1":" and j.id=?"),
            (r,n)->new AiDtos.Job(r.getObject("id",UUID.class),mapId,r.getString("operation"),r.getString("status"),
                    r.getString("message"),r.getString("model"),r.getString("embedding_model")),
            id==null?new Object[]{mapId,owner}:new Object[]{mapId,owner,id});
    }
}

package org.teza.backend.knowledge;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.Transactional;

@Service
class SimilarityService {
    private final JdbcTemplate db;
    private final AiProvider ai;
    private final ObjectMapper json;
    private final TransactionTemplate tx;
    SimilarityService(JdbcTemplate db, AiProvider ai, ObjectMapper json, PlatformTransactionManager tm) {
        this.db=db; this.ai=ai; this.json=json; this.tx=new TransactionTemplate(tm);
    }
    static String text(KnowledgeDtos.ArgumentView a) { return a.conclusion()+"\n"+a.premises()+"\n"+a.conditions(); }
    static String hash(String text) {
        try { return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(text.getBytes(StandardCharsets.UTF_8))); }
        catch (Exception e) { throw new IllegalStateException("SHA-256 unavailable"); }
    }
    record Pending(UUID id, String text, String hash) { }
    // One bounded batch, no SQL transaction across the external HTTP call.
    String update(UUID mapId, String owner) {
        var pending=db.query("""
            select a.id,a.conclusion,a.premises,a.conditions from arguments a
            join analysis_cases c on c.id=a.case_id
            left join argument_embeddings e on e.argument_id=a.id and e.model=?
            where c.id=? and c.created_by=? and e.argument_id is null
            order by a.created_at,a.id limit 12
            """, (r,n)-> {
                String t=r.getString("conclusion")+"\n"+r.getString("premises")+"\n"+r.getString("conditions");
                return new Pending(r.getObject("id",UUID.class),t,hash(t));
            }, ai.embeddingModel(),mapId,owner);
        for (var p:pending) {
            double[] vector=ai.embed(List.of(p.text())).getFirst();
            tx.executeWithoutResult(status -> cache(mapId,owner,p,vector));
        }
        tx.executeWithoutResult(status -> {
            var locks=db.query("select id from analysis_cases where id=? and created_by=? for update", (r,n)->r.getObject(1),mapId,owner);
            if (locks.isEmpty()) return;
            // Only recompute edges touching this map; all candidates are already cached public vectors.
            db.update("delete from argument_similarities where from_id in (select id from arguments where case_id=?) or to_id in (select id from arguments where case_id=?)",mapId,mapId);
            var corpus=db.query("""
                select a.id,a.case_id,e.vector,e.text_hash from argument_embeddings e join arguments a on a.id=e.argument_id
                join analysis_cases c on c.id=a.case_id where c.visibility='public' and e.model=?
                """,(r,n)-> {
                    try { return new Vector(r.getObject("id",UUID.class),r.getObject("case_id",UUID.class),json.readValue(r.getString("vector"),double[].class),r.getString("text_hash")); }
                    catch(Exception e) { throw new IllegalStateException("Invalid stored vector"); }
                },ai.embeddingModel());
            for (var a:corpus) if (a.map().equals(mapId)) for (var b:corpus) {
                if (a.id().equals(b.id()) || a.values().length!=b.values().length) continue;
                double score=cosine(a.values(),b.values());
                if (score<0.8) continue;
                edge(a,b,score); edge(b,a,score);
            }
        });
        Long remaining=db.queryForObject("select count(*) from arguments a left join argument_embeddings e on e.argument_id=a.id and e.model=? where a.case_id=? and e.argument_id is null",Long.class,ai.embeddingModel(),mapId);
        return "Похожесть обновлена. Новых векторов: "+pending.size()+ (remaining!=null && remaining>0 ? ". Осталось: "+remaining+"; можно запустить ещё раз." : ".");
    }
    private void cache(UUID mapId,String owner,Pending p,double[] vector) {
        var locks=db.query("select id from analysis_cases where id=? and created_by=? for update", (r,n)->r.getObject(1),mapId,owner);
        if (locks.isEmpty()) throw new IllegalStateException("Map no longer available");
        var current=db.query("select conclusion,premises,conditions from arguments where id=? and case_id=?",
                (r,n)->hash(r.getString(1)+"\n"+r.getString(2)+"\n"+r.getString(3)),p.id(),mapId);
        if (current.isEmpty() || !current.getFirst().equals(p.hash())) return;
        try {
            db.update("""
                insert into argument_embeddings(argument_id,model,text_hash,vector) values(?,?,?,?::jsonb)
                on conflict(argument_id) do update set model=excluded.model,text_hash=excluded.text_hash,
                vector=excluded.vector,updated_at=now()
                """,p.id(),ai.embeddingModel(),p.hash(),json.writeValueAsString(vector));
        } catch (com.fasterxml.jackson.core.JsonProcessingException e) { throw new IllegalStateException("Invalid vector"); }
    }
    record Vector(UUID id, UUID map, double[] values, String hash) { }
    private void edge(Vector a, Vector b, double score) {
        db.update("insert into argument_similarities(from_id,to_id,model,score,from_hash,to_hash) values(?,?,?,?,?,?) on conflict(from_id,to_id) do update set model=excluded.model,score=excluded.score,from_hash=excluded.from_hash,to_hash=excluded.to_hash",a.id(),b.id(),ai.embeddingModel(),score,a.hash(),b.hash());
    }
    static double cosine(double[] a, double[] b) {
        double dot=0,aa=0,bb=0;
        for(int i=0;i<a.length;i++) { dot+=a[i]*b[i]; aa+=a[i]*a[i]; bb+=b[i]*b[i]; }
        return aa==0 || bb==0 ? 0 : Math.max(-1,Math.min(1,dot/Math.sqrt(aa*bb)));
    }
    @Transactional(readOnly=true)
    List<AiDtos.Similar> similar(UUID id) {
        // Recheck both visibilities and both vector models on every public read.
        return db.query("""
            select b.id,b.conclusion,q.id question_id,q.title,s.model,s.score from argument_similarities s
            join arguments a on a.id=s.from_id join analysis_cases ca on ca.id=a.case_id
            join arguments b on b.id=s.to_id join analysis_cases cb on cb.id=b.case_id
            join questions q on q.id=cb.question_id
            join argument_embeddings ea on ea.argument_id=a.id and ea.model=s.model
            join argument_embeddings eb on eb.argument_id=b.id and eb.model=s.model
            where ea.text_hash=s.from_hash and eb.text_hash=s.to_hash and s.from_id=? and ca.visibility='public' and cb.visibility='public' and s.model=?
            order by s.score desc,b.id limit 8
            """,(r,n)->new AiDtos.Similar(r.getObject("id",UUID.class),r.getString("conclusion"),
                r.getObject("question_id",UUID.class),r.getString("title"),r.getString("model"),r.getDouble("score"),"similar_to"),id,ai.embeddingModel());
    }
}

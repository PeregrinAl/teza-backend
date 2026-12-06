package org.teza.backend.knowledge;

import static org.teza.backend.knowledge.KnowledgeDtos.*;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.List;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

@Service
@Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
class KnowledgeService {
    private final JdbcTemplate db;
    KnowledgeService(JdbcTemplate db) { this.db = db; }
    private static UUID uuid(ResultSet r, String field) throws SQLException { return r.getObject(field, UUID.class); }
    private static ResponseStatusException missing() { return new ResponseStatusException(HttpStatus.NOT_FOUND, "Map or argument not found"); }
    private static ResponseStatusException invalid(String reason) { return new ResponseStatusException(HttpStatus.BAD_REQUEST, reason); }

    List<CatalogItem> catalog(String query, int page) {
        // Literal substring match: '%' and '_' in user input are not wildcards.
        return db.query("""
            select q.id, q.title, (select count(*) from arguments a join analysis_cases c on c.id=a.case_id
                where c.question_id=q.id and c.visibility='public') argument_count
            from questions q where exists (select 1 from analysis_cases c where c.question_id=q.id and c.visibility='public')
            and position(lower(?) in lower(q.title)) > 0 order by q.created_at desc, q.id desc limit 20 offset ?
            """, (r, n) -> new CatalogItem(uuid(r, "id"), r.getString("title"), r.getLong("argument_count")), query, (long) page * 20);
    }
    List<MapSummary> mine(String owner, int page) {
        return db.query("""
            select c.id, c.question_id, q.title question_title, c.title, c.visibility, c.version,
                (select count(*) from arguments a where a.case_id=c.id) argument_count
            from analysis_cases c join questions q on q.id=c.question_id where c.created_by=?
            order by c.created_at desc, c.id desc limit 20 offset ?
            """, (r, n) -> new MapSummary(uuid(r, "id"), uuid(r, "question_id"), r.getString("question_title"),
                r.getString("title"), r.getString("visibility"), r.getLong("version"), r.getLong("argument_count")), owner, (long) page * 20);
    }
    MapView map(UUID id, String owner) {
        var head = db.query("""
            select c.*, q.title question_title from analysis_cases c join questions q on q.id=c.question_id
            where c.id=? and c.created_by=?
            """, (r, n) -> new MapSummary(uuid(r, "id"), uuid(r, "question_id"), r.getString("question_title"),
                r.getString("title"), r.getString("visibility"), r.getLong("version"), 0), id, owner);
        if (head.isEmpty()) throw missing();
        var m = head.getFirst();
        return new MapView(m.id(), m.questionId(), m.questionTitle(), m.title(), m.visibility(), m.version(),
                arguments("c.id=? and c.created_by=?", id, owner), relations("c.id=? and c.created_by=?", id, owner));
    }
    PublicGraph graph(UUID questionId) {
        var titles = db.query("""
            select title from questions q where q.id=? and exists (
                select 1 from analysis_cases c where c.question_id=q.id and c.visibility='public')
            """, (r, n) -> r.getString(1), questionId);
        if (titles.isEmpty()) throw missing();
        return new PublicGraph(questionId, titles.getFirst(),
                arguments("c.question_id=? and c.visibility='public'", questionId),
                relations("c.question_id=? and c.visibility='public'", questionId));
    }
    private List<ArgumentView> arguments(String scope, Object... params) {
        return db.query("select a.* from arguments a join analysis_cases c on c.id=a.case_id where " + scope
                + " order by a.created_at,a.id", (r, n) -> new ArgumentView(uuid(r, "id"), r.getString("conclusion"),
                    r.getString("premises"), r.getString("conditions"), r.getString("origin")), params);
    }
    private List<RelationView> relations(String scope, Object... params) {
        return db.query("select r.* from argument_relations r join analysis_cases c on c.id=r.case_id where " + scope
                + " order by r.id", (r, n) -> new RelationView(uuid(r, "id"), uuid(r, "from_id"), uuid(r, "to_id"), r.getString("relation_type")), params);
    }
    @Transactional(isolation = Isolation.READ_COMMITTED)
    MapView create(CreateMap input, String owner) {
        UUID questionId = input.questionId();
        if (questionId == null) {
            questionId = UUID.randomUUID();
            db.update("""
                insert into questions(id,title,description,question_type,created_by,created_at,updated_at,version)
                values(?,?,'','PRACTICAL',?,now(),now(),0)
                """, questionId, input.questionTitle().strip(), owner);
        } else {
            Integer allowed = db.queryForObject("""
                select count(*) from questions q where q.id=? and (q.created_by=? or exists (
                    select 1 from analysis_cases c where c.question_id=q.id and c.visibility='public'))
                """, Integer.class, questionId, owner);
            if (allowed == null || allowed == 0) throw missing();
        }
        UUID id = UUID.randomUUID();
        db.update("""
            insert into analysis_cases(id,question_id,title,status,created_by,created_at,source_version)
            values(?,?,?,'draft',?,now(),null)
            """, id, questionId, input.questionTitle().strip(), owner);
        return map(id, owner);
    }
    @Transactional(isolation = Isolation.READ_COMMITTED)
    MapView applyProposal(UUID id, String owner, long version, AiDtos.Proposal proposal, boolean extracted) {
        lock(id, owner, version);
        var ids = proposal.arguments().stream().map(a -> UUID.randomUUID()).toList();
        for (int i=0; i<ids.size(); i++) {
            var a=proposal.arguments().get(i);
            db.update("insert into arguments(id,case_id,conclusion,premises,conditions,origin,extraction_method) values(?,?,?,?,?,?,?)",
                    ids.get(i), id, a.conclusion().strip(), a.premises(), a.conditions(), extracted ? "social" : "ai", "ai");
        }
        for (var r:proposal.relations())
            db.update("insert into argument_relations(id,case_id,from_id,to_id,relation_type) values(?,?,?,?,?) on conflict do nothing",
                    UUID.randomUUID(), id, ids.get(r.from()), ids.get(r.to()), r.type());
        return finish(id, owner);
    }
    // Serialize commands per map. Check ownership before revealing its version.
    private void lock(UUID id, String owner, long version) {
        var versions = db.query("select version from analysis_cases where id=? and created_by=? for update",
                (r, n) -> r.getLong(1), id, owner);
        if (versions.isEmpty()) throw missing();
        if (versions.getFirst() != version) throw new ResponseStatusException(HttpStatus.CONFLICT, "Map changed; reload before editing");
    }
    private MapView finish(UUID id, String owner) {
        db.update("update analysis_cases set version=version+1 where id=?", id);
        return map(id, owner);
    }
    @Transactional(isolation = Isolation.READ_COMMITTED)
    MapView visibility(UUID id, String owner, VisibilityChange input) {
        lock(id, owner, input.version());
        db.update("update analysis_cases set visibility=? where id=?", input.visibility(), id);
        return finish(id, owner);
    }
    @Transactional(isolation = Isolation.READ_COMMITTED)
    MapView saveArgument(UUID id, String owner, UUID argumentId, ArgumentChange input) {
        lock(id, owner, input.version());
        if (argumentId == null) {
            db.update("insert into arguments(id,case_id,conclusion,premises,conditions,origin) values(?,?,?,?,?,'manual')",
                    UUID.randomUUID(), id, input.conclusion().strip(), input.premises(), input.conditions());
        } else {
            int count = db.update("update arguments set conclusion=?,premises=?,conditions=? where id=? and case_id=?",
                    input.conclusion().strip(), input.premises(), input.conditions(), argumentId, id);
            if (count == 0) throw missing();
        }
        return finish(id, owner);
    }
    @Transactional(isolation = Isolation.READ_COMMITTED)
    MapView deleteArgument(UUID id, String owner, UUID argumentId, long version) {
        lock(id, owner, version);
        if (db.update("delete from arguments where id=? and case_id=?", argumentId, id) == 0) throw missing();
        return finish(id, owner);
    }
    @Transactional(isolation = Isolation.READ_COMMITTED)
    MapView addRelation(UUID id, String owner, RelationChange input) {
        lock(id, owner, input.version());
        if (input.fromId().equals(input.toId())) throw invalid("Choose two distinct arguments");
        Integer count = db.queryForObject("select count(*) from arguments where case_id=? and id in (?,?)",
                Integer.class, id, input.fromId(), input.toId());
        if (count == null || count != 2) throw invalid("Both arguments must belong to this map");
        // Duplicate command is harmless, but stale versions still return 409.
        db.update("""
            insert into argument_relations(id,case_id,from_id,to_id,relation_type) values(?,?,?,?,?)
            on conflict(case_id,from_id,to_id,relation_type) do nothing
            """, UUID.randomUUID(), id, input.fromId(), input.toId(), input.type());
        return finish(id, owner);
    }
    @Transactional(isolation = Isolation.READ_COMMITTED)
    MapView deleteRelation(UUID id, String owner, UUID relationId, long version) {
        lock(id, owner, version);
        if (db.update("delete from argument_relations where id=? and case_id=?", relationId, id) == 0) throw missing();
        return finish(id, owner);
    }
}

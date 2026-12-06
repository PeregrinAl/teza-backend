ALTER TABLE arguments ADD COLUMN extraction_method VARCHAR(10) NOT NULL DEFAULT 'manual';
CREATE TABLE ai_jobs (
    id UUID PRIMARY KEY,
    case_id UUID NOT NULL REFERENCES analysis_cases(id) ON DELETE CASCADE,
    operation VARCHAR(20) NOT NULL,
    status VARCHAR(20) NOT NULL,
    message VARCHAR(500) NOT NULL DEFAULT '',
    provider VARCHAR(30) NOT NULL DEFAULT 'novita',
    model VARCHAR(200) NOT NULL,
    embedding_model VARCHAR(200) NOT NULL,
    prompt_version VARCHAR(30) NOT NULL DEFAULT 'knowledge-v1',
    schema_version VARCHAR(30) NOT NULL DEFAULT 'graph-v1',
    source_type VARCHAR(20),
    preparation_note VARCHAR(1000),
    created_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    updated_at TIMESTAMPTZ NOT NULL DEFAULT now()
);
CREATE UNIQUE INDEX ai_jobs_active_map ON ai_jobs(case_id) WHERE status IN ('queued','running');
CREATE TABLE argument_embeddings (
    argument_id UUID PRIMARY KEY REFERENCES arguments(id) ON DELETE CASCADE,
    model VARCHAR(200) NOT NULL,
    text_hash VARCHAR(64) NOT NULL,
    vector JSONB NOT NULL,
    updated_at TIMESTAMPTZ NOT NULL DEFAULT now()
);
CREATE TABLE argument_similarities (
    from_id UUID NOT NULL REFERENCES arguments(id) ON DELETE CASCADE,
    to_id UUID NOT NULL REFERENCES arguments(id) ON DELETE CASCADE,
    model VARCHAR(200) NOT NULL,
    score DOUBLE PRECISION NOT NULL,
    from_hash VARCHAR(64) NOT NULL,
    to_hash VARCHAR(64) NOT NULL,
    relation_type VARCHAR(20) NOT NULL DEFAULT 'similar_to' CHECK (relation_type='similar_to'),
    PRIMARY KEY(from_id,to_id),
    CHECK (from_id<>to_id)
);
-- Invalidate synchronously, including edits through existing services.
CREATE FUNCTION invalidate_argument_embedding() RETURNS trigger LANGUAGE plpgsql AS $$
BEGIN
    IF ROW(OLD.conclusion,OLD.premises,OLD.conditions) IS DISTINCT FROM ROW(NEW.conclusion,NEW.premises,NEW.conditions) THEN
        DELETE FROM argument_similarities WHERE from_id=OLD.id OR to_id=OLD.id;
        DELETE FROM argument_embeddings WHERE argument_id=OLD.id;
    END IF;
    RETURN NEW;
END $$;
CREATE TRIGGER argument_content_changed BEFORE UPDATE ON arguments FOR EACH ROW EXECUTE FUNCTION invalidate_argument_embedding();
CREATE FUNCTION invalidate_map_similarity() RETURNS trigger LANGUAGE plpgsql AS $$
BEGIN
    IF OLD.visibility IS DISTINCT FROM NEW.visibility THEN
        DELETE FROM argument_similarities WHERE from_id IN (SELECT id FROM arguments WHERE case_id=OLD.id)
            OR to_id IN (SELECT id FROM arguments WHERE case_id=OLD.id);
    END IF;
    RETURN NEW;
END $$;
CREATE TRIGGER map_visibility_changed BEFORE UPDATE OF visibility ON analysis_cases FOR EACH ROW EXECUTE FUNCTION invalidate_map_similarity();

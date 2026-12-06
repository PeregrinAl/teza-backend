-- Additive migration: existing cases remain private; source retention is unchanged.
ALTER TABLE analysis_cases ADD COLUMN visibility VARCHAR(10) NOT NULL DEFAULT 'private'
    CHECK (visibility IN ('private', 'public'));
ALTER TABLE analysis_cases ADD COLUMN version BIGINT NOT NULL DEFAULT 0;
ALTER TABLE analysis_cases ALTER COLUMN source_id DROP NOT NULL;
ALTER TABLE analysis_cases ALTER COLUMN source_type DROP NOT NULL;
ALTER TABLE analysis_cases ALTER COLUMN preparation_note DROP NOT NULL;
ALTER TABLE analysis_cases ALTER COLUMN source_version DROP NOT NULL;
ALTER TABLE analysis_cases ALTER COLUMN source_expires_at DROP NOT NULL;
ALTER TABLE analysis_cases ADD CONSTRAINT source_document_complete CHECK (
    (source_id IS NULL AND source_type IS NULL AND source_text IS NULL AND preparation_note IS NULL
        AND source_version IS NULL AND source_expires_at IS NULL)
    OR (source_id IS NOT NULL AND source_type IS NOT NULL AND preparation_note IS NOT NULL
        AND source_version IS NOT NULL AND source_expires_at IS NOT NULL));
CREATE INDEX analysis_cases_owner_idx ON analysis_cases(created_by, created_at DESC, id DESC);
CREATE INDEX analysis_cases_public_idx ON analysis_cases(question_id) WHERE visibility = 'public';
CREATE TABLE arguments (
    id UUID PRIMARY KEY,
    case_id UUID NOT NULL REFERENCES analysis_cases(id) ON DELETE CASCADE,
    conclusion VARCHAR(2000) NOT NULL CHECK (length(trim(conclusion)) > 0),
    premises VARCHAR(8000) NOT NULL DEFAULT '',
    conditions VARCHAR(2000) NOT NULL DEFAULT '',
    origin VARCHAR(10) NOT NULL CHECK (origin IN ('manual', 'social', 'ai')),
    created_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    UNIQUE (case_id, id)
);
CREATE INDEX arguments_case_idx ON arguments(case_id, created_at, id);
CREATE TABLE argument_relations (
    id UUID PRIMARY KEY,
    case_id UUID NOT NULL REFERENCES analysis_cases(id) ON DELETE CASCADE,
    from_id UUID NOT NULL,
    to_id UUID NOT NULL,
    relation_type VARCHAR(20) NOT NULL CHECK (relation_type IN ('supports', 'rebuts', 'undercuts')),
    FOREIGN KEY (case_id, from_id) REFERENCES arguments(case_id, id) ON DELETE CASCADE,
    FOREIGN KEY (case_id, to_id) REFERENCES arguments(case_id, id) ON DELETE CASCADE,
    CHECK (from_id <> to_id),
    UNIQUE (case_id, from_id, to_id, relation_type)
);

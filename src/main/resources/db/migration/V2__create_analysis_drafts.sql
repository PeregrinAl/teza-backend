CREATE TABLE analysis_cases (
    id UUID PRIMARY KEY,
    question_id UUID NOT NULL REFERENCES questions(id),
    title VARCHAR(300) NOT NULL CHECK (length(trim(title)) > 0),
    status VARCHAR(20) NOT NULL DEFAULT 'draft' CHECK (status = 'draft'),
    created_by VARCHAR(255) NOT NULL,
    created_at TIMESTAMPTZ NOT NULL,
    source_id UUID NOT NULL UNIQUE,
    source_type VARCHAR(20) NOT NULL CHECK (source_type IN ('SYNTHETIC', 'PREPARED')),
    source_text TEXT CHECK (length(source_text) <= 20000),
    preparation_note VARCHAR(1000) NOT NULL CHECK (length(trim(preparation_note)) > 0),
    source_version INTEGER NOT NULL DEFAULT 1 CHECK (source_version = 1),
    source_expires_at TIMESTAMPTZ NOT NULL
);
CREATE INDEX analysis_cases_question_owner_date_idx
    ON analysis_cases (question_id, created_by, created_at DESC, id DESC);
CREATE INDEX analysis_cases_source_expiry_idx ON analysis_cases(source_expires_at)
    WHERE source_text IS NOT NULL;

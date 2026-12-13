-- CloudOps 全量幂等数据库基线初始化脚本（合并自历史 000-024 迁移）
-- 新库直接依次执行：001_init_schema.sql -> 025_add_autonomous_agent_curation_fields.sql

CREATE TABLE IF NOT EXISTS users (
    id BIGSERIAL PRIMARY KEY,
    username VARCHAR(50) NOT NULL UNIQUE,
    password_hash VARCHAR(255) NOT NULL,
    display_name VARCHAR(50),
    email VARCHAR(100) NOT NULL UNIQUE,
    role VARCHAR(30) NOT NULL DEFAULT 'USER',
    status INTEGER NOT NULL DEFAULT 1,
    token_version INTEGER NOT NULL DEFAULT 0,
    created_time TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_time TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP
);
CREATE INDEX IF NOT EXISTS idx_users_email_lower ON users (lower(email));

CREATE TABLE IF NOT EXISTS user_oauth_identities (
    id BIGSERIAL PRIMARY KEY,
    user_id BIGINT NOT NULL REFERENCES users(id) ON DELETE CASCADE,
    provider VARCHAR(20) NOT NULL CHECK (provider IN ('google', 'github')),
    provider_subject VARCHAR(255) NOT NULL,
    linked_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
    last_login_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT uq_user_oauth_provider_subject UNIQUE (provider, provider_subject),
    CONSTRAINT uq_user_oauth_provider_per_user UNIQUE (user_id, provider)
);
CREATE INDEX IF NOT EXISTS idx_user_oauth_identities_user_id ON user_oauth_identities (user_id);

CREATE TABLE IF NOT EXISTS tickets (
    id BIGSERIAL PRIMARY KEY,
    title VARCHAR(100) NOT NULL,
    description TEXT NOT NULL,
    status VARCHAR(30) NOT NULL DEFAULT 'OPEN',
    priority VARCHAR(20) NOT NULL DEFAULT 'MEDIUM',
    created_by BIGINT NOT NULL,
    assigned_to BIGINT,
    created_time TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_time TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP
);

CREATE TABLE IF NOT EXISTS knowledge_articles (
    id BIGSERIAL PRIMARY KEY,
    title VARCHAR(150) NOT NULL,
    content TEXT NOT NULL,
    category VARCHAR(50),
    created_by BIGINT NOT NULL,
    status VARCHAR(30) NOT NULL DEFAULT 'PUBLISHED',
    created_time TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_time TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP
);

CREATE TABLE IF NOT EXISTS knowledge_article_chunks (
    id BIGSERIAL PRIMARY KEY,
    article_id BIGINT NOT NULL REFERENCES knowledge_articles(id),
    chunk_index INTEGER NOT NULL,
    section_title VARCHAR(160) NOT NULL,
    section_type VARCHAR(50) NOT NULL,
    concept_tags VARCHAR(500),
    content TEXT NOT NULL,
    status VARCHAR(30) NOT NULL DEFAULT 'ACTIVE',
    created_time TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_time TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP
);
CREATE INDEX IF NOT EXISTS idx_knowledge_article_chunks_article_status ON knowledge_article_chunks (article_id, status, chunk_index);
CREATE INDEX IF NOT EXISTS idx_knowledge_article_chunks_section_type ON knowledge_article_chunks (section_type);
CREATE INDEX IF NOT EXISTS idx_knowledge_article_chunks_content ON knowledge_article_chunks USING gin (to_tsvector('english', content));
CREATE INDEX IF NOT EXISTS idx_knowledge_article_chunks_tags ON knowledge_article_chunks USING gin (to_tsvector('english', coalesce(concept_tags, '')));

CREATE TABLE IF NOT EXISTS documents (
    id BIGSERIAL PRIMARY KEY,
    original_filename VARCHAR(255) NOT NULL,
    content_type VARCHAR(100),
    file_size BIGINT NOT NULL,
    category VARCHAR(50),
    uploaded_by BIGINT NOT NULL,
    status VARCHAR(30) NOT NULL DEFAULT 'ACTIVE',
    created_time TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_time TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP
);

CREATE TABLE IF NOT EXISTS document_chunks (
    id BIGSERIAL PRIMARY KEY,
    document_id BIGINT NOT NULL,
    chunk_index INTEGER NOT NULL,
    content TEXT NOT NULL,
    status VARCHAR(30) NOT NULL DEFAULT 'ACTIVE',
    created_time TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_time TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP
);
CREATE INDEX IF NOT EXISTS idx_document_chunks_document_id ON document_chunks (document_id);
CREATE INDEX IF NOT EXISTS idx_document_chunks_status ON document_chunks (status);
CREATE INDEX IF NOT EXISTS idx_document_chunks_document_status ON document_chunks (document_id, status, chunk_index);
CREATE INDEX IF NOT EXISTS idx_document_chunks_content ON document_chunks USING gin (to_tsvector('english', content));

CREATE TABLE IF NOT EXISTS ai_question_logs (
    id BIGSERIAL PRIMARY KEY,
    user_id BIGINT NOT NULL,
    question TEXT NOT NULL,
    answer TEXT NOT NULL,
    source_article_id BIGINT,
    source_title VARCHAR(150),
    source_type VARCHAR(30),
    source_document_id BIGINT,
    source_document_name VARCHAR(255),
    source_chunk_id BIGINT,
    source_chunk_index INTEGER,
    suggest_create_ticket BOOLEAN NOT NULL DEFAULT FALSE,
    created_ticket_id BIGINT,
    feedback VARCHAR(20),
    feedback_comment TEXT,
    feedback_time TIMESTAMP,
    answer_mode VARCHAR(30) NOT NULL DEFAULT 'NONE',
    answer_engine VARCHAR(30) NOT NULL DEFAULT 'DETERMINISTIC',
    internal_attempted BOOLEAN NOT NULL DEFAULT FALSE,
    internal_sufficient BOOLEAN NOT NULL DEFAULT FALSE,
    web_attempted BOOLEAN NOT NULL DEFAULT FALSE,
    web_succeeded BOOLEAN NOT NULL DEFAULT FALSE,
    web_sufficient BOOLEAN NOT NULL DEFAULT FALSE,
    llm_attempted BOOLEAN NOT NULL DEFAULT FALSE,
    llm_succeeded BOOLEAN NOT NULL DEFAULT FALSE,
    retrieval_failure_reason VARCHAR(100),
    total_latency_ms BIGINT,
    retrieval_trace_json JSONB,
    llm_provider VARCHAR(80),
    llm_model VARCHAR(120),
    llm_input_tokens INTEGER,
    llm_output_tokens INTEGER,
    llm_total_tokens INTEGER,
    llm_estimated_cost NUMERIC(18, 8),
    llm_currency VARCHAR(8),
    llm_usage_estimated BOOLEAN,
    llm_retry_count INTEGER,
    llm_latency_ms BIGINT,
    llm_request_status VARCHAR(30),
    llm_error_category VARCHAR(80),
    created_time TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP
);
CREATE INDEX IF NOT EXISTS idx_ai_question_logs_answer_mode_created ON ai_question_logs (answer_mode, created_time DESC);
CREATE INDEX IF NOT EXISTS idx_ai_question_logs_llm_status_created ON ai_question_logs (llm_request_status, created_time DESC);

CREATE TABLE IF NOT EXISTS web_evidence (
    id BIGSERIAL PRIMARY KEY,
    question TEXT NOT NULL,
    query VARCHAR(300) NOT NULL,
    title VARCHAR(300),
    url TEXT,
    domain VARCHAR(200),
    snippet TEXT,
    extracted_content TEXT,
    suggested_article_title VARCHAR(150),
    suggested_article_content TEXT,
    category VARCHAR(50),
    credibility_score NUMERIC(5, 2),
    evidence_origin VARCHAR(30) NOT NULL DEFAULT 'WEB_SEARCH',
    status VARCHAR(30) NOT NULL DEFAULT 'NEEDS_REVIEW',
    created_by BIGINT,
    reviewed_by BIGINT,
    converted_article_id BIGINT,
    created_time TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
    reviewed_time TIMESTAMP
);
CREATE INDEX IF NOT EXISTS idx_web_evidence_status ON web_evidence (status);
CREATE INDEX IF NOT EXISTS idx_web_evidence_created_time ON web_evidence (created_time DESC);
CREATE INDEX IF NOT EXISTS idx_web_evidence_domain ON web_evidence (domain);
CREATE INDEX IF NOT EXISTS idx_web_evidence_origin ON web_evidence (evidence_origin);

CREATE TABLE IF NOT EXISTS web_evidence_sources (
    id BIGSERIAL PRIMARY KEY,
    evidence_id BIGINT NOT NULL REFERENCES web_evidence(id) ON DELETE CASCADE,
    title VARCHAR(300),
    url TEXT NOT NULL,
    domain VARCHAR(200),
    excerpt TEXT,
    credibility_score NUMERIC(5, 2),
    source_rank INTEGER NOT NULL,
    source_type VARCHAR(60),
    official_source BOOLEAN NOT NULL DEFAULT FALSE,
    published_time TIMESTAMP,
    retrieved_time TIMESTAMP,
    source_status VARCHAR(40) NOT NULL DEFAULT 'RETRIEVED',
    created_time TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
    UNIQUE (evidence_id, url)
);
CREATE INDEX IF NOT EXISTS idx_web_evidence_sources_evidence_rank ON web_evidence_sources (evidence_id, source_rank);
CREATE INDEX IF NOT EXISTS idx_web_evidence_sources_quality ON web_evidence_sources (official_source DESC, credibility_score DESC, source_rank);

CREATE TABLE IF NOT EXISTS document_knowledge_candidates (
    id BIGSERIAL PRIMARY KEY,
    document_id BIGINT NOT NULL,
    chunk_id BIGINT,
    title VARCHAR(180) NOT NULL,
    content TEXT NOT NULL,
    category VARCHAR(50),
    importance_score NUMERIC(5, 2),
    suggested_article_id BIGINT,
    suggested_action VARCHAR(30) NOT NULL DEFAULT 'CREATE_ARTICLE',
    status VARCHAR(30) NOT NULL DEFAULT 'NEEDS_REVIEW',
    created_by BIGINT,
    reviewed_by BIGINT,
    converted_article_id BIGINT,
    created_time TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
    reviewed_time TIMESTAMP
);
CREATE INDEX IF NOT EXISTS idx_document_knowledge_candidates_status ON document_knowledge_candidates (status);
CREATE INDEX IF NOT EXISTS idx_document_knowledge_candidates_document_id ON document_knowledge_candidates (document_id);
CREATE INDEX IF NOT EXISTS idx_document_knowledge_candidates_created_time ON document_knowledge_candidates (created_time DESC);
CREATE INDEX IF NOT EXISTS idx_document_knowledge_candidates_suggested_article ON document_knowledge_candidates (suggested_article_id);

CREATE TABLE IF NOT EXISTS knowledge_steward_tasks (
    id BIGSERIAL PRIMARY KEY,
    source_type VARCHAR(30) NOT NULL,
    source_id BIGINT NOT NULL,
    source_origin VARCHAR(30),
    source_title VARCHAR(300),
    source_question TEXT,
    source_excerpt TEXT,
    recommended_action VARCHAR(40) NOT NULL,
    target_domain VARCHAR(80) NOT NULL,
    target_article_id BIGINT,
    target_article_title VARCHAR(300),
    target_section VARCHAR(120),
    domain_confidence NUMERIC(5, 2) NOT NULL DEFAULT 0,
    coverage_confidence NUMERIC(5, 2) NOT NULL DEFAULT 0,
    source_quality NUMERIC(5, 2) NOT NULL DEFAULT 0,
    duplicate_risk NUMERIC(5, 2) NOT NULL DEFAULT 0,
    proposal_title VARCHAR(300) NOT NULL,
    proposal_content TEXT NOT NULL,
    reasoning TEXT,
    warnings TEXT,
    status VARCHAR(30) NOT NULL DEFAULT 'NEEDS_ADMIN_REVIEW',
    created_by BIGINT,
    reviewed_by BIGINT,
    converted_article_id BIGINT,
    created_time TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
    reviewed_time TIMESTAMP
);
CREATE UNIQUE INDEX IF NOT EXISTS idx_knowledge_steward_tasks_source_active
    ON knowledge_steward_tasks (source_type, source_id)
    WHERE status IN ('NEEDS_ADMIN_REVIEW', 'APPROVED');
CREATE INDEX IF NOT EXISTS idx_knowledge_steward_tasks_status ON knowledge_steward_tasks (status, created_time DESC);
CREATE INDEX IF NOT EXISTS idx_knowledge_steward_tasks_domain ON knowledge_steward_tasks (target_domain, status);

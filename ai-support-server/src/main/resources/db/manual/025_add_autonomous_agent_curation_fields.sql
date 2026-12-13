-- 025: 为自主知识整理 Agent 扩展可信度评估、执行轨迹、冲突检测与文章快照回滚字段
-- 仅做增量扩展，保持对历史数据的安全兼容。

ALTER TABLE knowledge_steward_tasks
    ADD COLUMN IF NOT EXISTS trust_score NUMERIC(5, 2),
    ADD COLUMN IF NOT EXISTS trust_grade VARCHAR(20),
    ADD COLUMN IF NOT EXISTS verification_status VARCHAR(40),
    ADD COLUMN IF NOT EXISTS auto_published BOOLEAN NOT NULL DEFAULT FALSE,
    ADD COLUMN IF NOT EXISTS agent_trace_json JSONB,
    ADD COLUMN IF NOT EXISTS evidence_urls TEXT,
    ADD COLUMN IF NOT EXISTS conflict_summary TEXT,
    ADD COLUMN IF NOT EXISTS before_title VARCHAR(300),
    ADD COLUMN IF NOT EXISTS before_content TEXT,
    ADD COLUMN IF NOT EXISTS after_content TEXT,
    ADD COLUMN IF NOT EXISTS created_new_article BOOLEAN NOT NULL DEFAULT FALSE,
    ADD COLUMN IF NOT EXISTS rolled_back_by BIGINT,
    ADD COLUMN IF NOT EXISTS rolled_back_time TIMESTAMP;

DROP INDEX IF EXISTS idx_knowledge_steward_tasks_source_active;

CREATE UNIQUE INDEX IF NOT EXISTS idx_knowledge_steward_tasks_source_active
    ON knowledge_steward_tasks (source_type, source_id)
    WHERE status IN ('NEEDS_ADMIN_REVIEW', 'APPROVED', 'AUTO_PUBLISHED', 'QUARANTINED');

CREATE INDEX IF NOT EXISTS idx_knowledge_steward_tasks_trust_status
    ON knowledge_steward_tasks (status, trust_score DESC, created_time DESC);

CREATE INDEX IF NOT EXISTS idx_knowledge_steward_tasks_auto_published
    ON knowledge_steward_tasks (auto_published, created_time DESC);

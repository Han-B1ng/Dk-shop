CREATE TABLE support_agent_runs (
  id BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
  session_id BIGINT NOT NULL REFERENCES support_sessions(id) ON DELETE CASCADE,
  message_id BIGINT REFERENCES support_messages(id) ON DELETE SET NULL,
  ai_mode VARCHAR(16) NOT NULL,
  model VARCHAR(64) NOT NULL,
  rounds INT NOT NULL DEFAULT 0,
  prompt_tokens INT NOT NULL DEFAULT 0,
  completion_tokens INT NOT NULL DEFAULT 0,
  total_tokens INT NOT NULL DEFAULT 0,
  latency_ms INT NOT NULL DEFAULT 0,
  tools_used TEXT NOT NULL DEFAULT '',
  fallback_reason VARCHAR(200),
  user_query_preview VARCHAR(160) NOT NULL DEFAULT '',
  created_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP
);

CREATE INDEX support_agent_runs_created_idx ON support_agent_runs(created_at DESC);
CREATE INDEX support_agent_runs_session_idx ON support_agent_runs(session_id, id DESC);

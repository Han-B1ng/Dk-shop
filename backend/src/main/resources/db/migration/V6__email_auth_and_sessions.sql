ALTER TABLE users
  ADD COLUMN email VARCHAR(254) UNIQUE CHECK (email = lower(email)),
  ADD COLUMN auth_version BIGINT NOT NULL DEFAULT 0;

CREATE TABLE auth_email_codes (
  email VARCHAR(254) NOT NULL,
  purpose VARCHAR(16) NOT NULL CHECK (purpose IN ('REGISTER', 'RESET', 'ADMIN_LOGIN')),
  digest BYTEA NOT NULL,
  expires_at TIMESTAMPTZ NOT NULL,
  failures INTEGER NOT NULL DEFAULT 0,
  PRIMARY KEY (email, purpose)
);
CREATE INDEX auth_email_codes_expiry_idx ON auth_email_codes (expires_at);

CREATE TABLE auth_code_limits (
  key VARCHAR(260) PRIMARY KEY,
  window_start TIMESTAMPTZ NOT NULL,
  last_request TIMESTAMPTZ NOT NULL,
  requests INTEGER NOT NULL
);
CREATE INDEX auth_code_limits_age_idx ON auth_code_limits (last_request);

CREATE TABLE auth_sessions (
  id VARCHAR(36) PRIMARY KEY,
  user_id BIGINT NOT NULL REFERENCES users (id) ON DELETE CASCADE,
  auth_version BIGINT NOT NULL,
  device VARCHAR(255) NOT NULL,
  last_active_at TIMESTAMPTZ NOT NULL
);
CREATE INDEX auth_sessions_user_idx ON auth_sessions (user_id, last_active_at DESC);
CREATE INDEX auth_sessions_age_idx ON auth_sessions (last_active_at);

CREATE TABLE service_requests (
  id BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
  request_no VARCHAR(32) NOT NULL UNIQUE,
  user_id BIGINT REFERENCES users(id) ON DELETE SET NULL,
  product_slug VARCHAR(120),
  service_title VARCHAR(120) NOT NULL,
  contact_info VARCHAR(160) NOT NULL,
  budget_range VARCHAR(80),
  expected_timeline VARCHAR(80),
  detail TEXT NOT NULL,
  status VARCHAR(24) NOT NULL DEFAULT 'PENDING'
    CHECK (status IN ('PENDING','QUOTED','IN_PROGRESS','DELIVERED','CLOSED')),
  admin_reply TEXT,
  internal_note TEXT,
  created_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
  updated_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP
);

CREATE INDEX service_requests_status_idx ON service_requests(status, created_at DESC);
CREATE INDEX service_requests_user_idx ON service_requests(user_id, created_at DESC);

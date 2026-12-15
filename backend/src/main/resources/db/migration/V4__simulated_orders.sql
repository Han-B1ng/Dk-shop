CREATE TABLE shop_orders (
  order_no UUID PRIMARY KEY,
  user_id BIGINT NOT NULL REFERENCES users(id),
  request_id UUID NOT NULL,
  reserved_sku_id BIGINT REFERENCES product_skus(id),
  slug VARCHAR(120) NOT NULL,
  title VARCHAR(120) NOT NULL,
  sku_name VARCHAR(100) NOT NULL,
  amount NUMERIC(12,2) NOT NULL CHECK (amount >= 0),
  contact VARCHAR(255) NOT NULL,
  fields JSONB NOT NULL CHECK (jsonb_typeof(fields) = 'object'),
  delivery_type VARCHAR(24) NOT NULL CHECK (delivery_type IN ('MANUAL','DOWNLOAD','LICENSE_KEY','API')),
  status VARCHAR(24) NOT NULL CHECK (status IN ('PENDING_PAYMENT','PROCESSING','COMPLETED','CANCELLED','CLOSED')),
  payment_status VARCHAR(10) NOT NULL CHECK (payment_status IN ('UNPAID','PAID')),
  delivery_status VARCHAR(24) NOT NULL CHECK (delivery_status IN ('PENDING','PROCESSING','DELIVERED','UNKNOWN','MANUAL_REVIEW','FAILED')),
  created_at TIMESTAMPTZ NOT NULL,
  expires_at TIMESTAMPTZ NOT NULL,
  check_after TIMESTAMPTZ,
  content TEXT,
  UNIQUE (user_id, request_id),
  CHECK ((status = 'PENDING_PAYMENT') = (reserved_sku_id IS NOT NULL)),
  CHECK ((delivery_status = 'UNKNOWN') = (check_after IS NOT NULL))
);
CREATE INDEX shop_orders_owner_idx ON shop_orders(user_id, created_at DESC);
CREATE INDEX shop_orders_sku_idx ON shop_orders(reserved_sku_id) WHERE reserved_sku_id IS NOT NULL;
CREATE INDEX shop_orders_expiry_idx ON shop_orders(expires_at) WHERE status = 'PENDING_PAYMENT';
CREATE INDEX shop_orders_check_idx ON shop_orders(check_after) WHERE check_after IS NOT NULL;

CREATE TABLE order_events (
  id BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
  order_no UUID NOT NULL REFERENCES shop_orders(order_no),
  at TIMESTAMPTZ NOT NULL DEFAULT clock_timestamp(),
  message TEXT NOT NULL
);
CREATE INDEX order_events_order_idx ON order_events(order_no, id);

CREATE TABLE order_payments (
  id BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
  order_no UUID NOT NULL REFERENCES shop_orders(order_no),
  at TIMESTAMPTZ NOT NULL DEFAULT clock_timestamp(),
  amount NUMERIC(12,2) NOT NULL CHECK (amount >= 0),
  status VARCHAR(10) NOT NULL CHECK (status IN ('SUCCESS','FAIL')),
  UNIQUE (order_no, status)
);

CREATE TABLE test_license_codes (
  id BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
  sku_id BIGINT REFERENCES product_skus(id) ON DELETE SET NULL,
  code VARCHAR(500) NOT NULL UNIQUE,
  order_no UUID UNIQUE REFERENCES shop_orders(order_no),
  used_at TIMESTAMPTZ,
  CHECK (used_at IS NULL OR order_no IS NOT NULL)
);
CREATE INDEX test_license_codes_stock_idx ON test_license_codes(sku_id, id) WHERE order_no IS NULL;

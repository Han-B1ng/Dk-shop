-- Line 4 (M4-B): Real online payment (Alipay / WeChat Pay / Manual QR) & Hongyu auto-procurement ledger
-- Reserved Flyway version: V9

ALTER TABLE shop_orders
  ADD COLUMN payment_channel VARCHAR(24) CHECK (payment_channel IN ('ALIPAY', 'WECHAT', 'MANUAL_QR', 'SIMULATED')),
  ADD COLUMN paid_at TIMESTAMPTZ,
  ADD COLUMN payment_ref VARCHAR(128);

CREATE TABLE payment_transactions (
  id BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
  payment_no VARCHAR(64) NOT NULL UNIQUE,
  order_no UUID NOT NULL REFERENCES shop_orders(order_no),
  channel VARCHAR(24) NOT NULL CHECK (channel IN ('ALIPAY', 'WECHAT', 'MANUAL_QR')),
  status VARCHAR(24) NOT NULL CHECK (status IN ('PENDING', 'PAID', 'FAILED', 'CLOSED', 'REFUNDED')),
  amount NUMERIC(12, 2) NOT NULL CHECK (amount >= 0),
  provider_trade_no VARCHAR(128),
  pay_url TEXT,
  raw_notify JSONB,
  confirmed_by VARCHAR(100),
  paid_at TIMESTAMPTZ,
  created_at TIMESTAMPTZ NOT NULL DEFAULT clock_timestamp(),
  updated_at TIMESTAMPTZ NOT NULL DEFAULT clock_timestamp()
);

CREATE INDEX payment_transactions_order_idx ON payment_transactions(order_no, id DESC);
CREATE UNIQUE INDEX payment_transactions_order_paid_uidx
  ON payment_transactions(order_no) WHERE status = 'PAID';
CREATE UNIQUE INDEX payment_transactions_provider_trade_uidx
  ON payment_transactions(channel, provider_trade_no) WHERE provider_trade_no IS NOT NULL;

ALTER TABLE supplier_products
  ADD COLUMN auto_procure_enabled BOOLEAN NOT NULL DEFAULT FALSE,
  ADD COLUMN min_profit_amount NUMERIC(12, 2) CHECK (min_profit_amount IS NULL OR min_profit_amount >= 0);

CREATE TABLE procurement_orders (
  id BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
  request_no VARCHAR(18) NOT NULL UNIQUE CHECK (request_no ~ '^[0-9]{18}$'),
  order_no UUID NOT NULL UNIQUE REFERENCES shop_orders(order_no),
  supplier_code VARCHAR(32) NOT NULL DEFAULT 'HONGYU',
  external_product_id VARCHAR(64) NOT NULL,
  quantity INT NOT NULL DEFAULT 1 CHECK (quantity > 0),
  sale_amount NUMERIC(12, 2) NOT NULL CHECK (sale_amount >= 0),
  quoted_cost NUMERIC(12, 2) CHECK (quoted_cost IS NULL OR quoted_cost >= 0),
  min_profit_required NUMERIC(12, 2) CHECK (min_profit_required IS NULL OR min_profit_required >= 0),
  status VARCHAR(32) NOT NULL CHECK (status IN (
    'PENDING',
    'QUOTED',
    'CIRCUIT_BROKEN',
    'SUBMITTED',
    'UNKNOWN_TIMEOUT',
    'DELIVERED',
    'FAILED',
    'MANUAL_FALLBACK'
  )),
  supplier_order_no VARCHAR(128),
  failure_reason TEXT,
  delivery_payload TEXT,
  next_query_at TIMESTAMPTZ,
  query_attempts INT NOT NULL DEFAULT 0 CHECK (query_attempts >= 0),
  created_at TIMESTAMPTZ NOT NULL DEFAULT clock_timestamp(),
  updated_at TIMESTAMPTZ NOT NULL DEFAULT clock_timestamp()
);

CREATE INDEX procurement_orders_timeout_idx
  ON procurement_orders(next_query_at)
  WHERE status = 'UNKNOWN_TIMEOUT' AND next_query_at IS NOT NULL;
CREATE INDEX procurement_orders_status_idx
  ON procurement_orders(status, created_at DESC);

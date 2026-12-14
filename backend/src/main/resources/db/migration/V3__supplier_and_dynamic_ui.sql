ALTER TABLE products
  ADD COLUMN featured BOOLEAN NOT NULL DEFAULT FALSE;

CREATE INDEX products_featured_idx ON products(featured, status, id);

CREATE TABLE supplier_products (
  id BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
  supplier_code VARCHAR(32) NOT NULL,
  external_id VARCHAR(64) NOT NULL,
  product_id BIGINT UNIQUE REFERENCES products(id) ON DELETE SET NULL,
  raw_name VARCHAR(255) NOT NULL,
  product_kind VARCHAR(24) NOT NULL DEFAULT 'GOODS' CHECK (product_kind IN ('GOODS', 'RECHARGE')),
  reference_price NUMERIC(12, 2) NOT NULL CHECK (reference_price >= 0),
  remote_active BOOLEAN NOT NULL DEFAULT TRUE,
  synced_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
  UNIQUE (supplier_code, external_id)
);

INSERT INTO categories(slug, name) VALUES
  ('ai-goods', 'AI 商品'),
  ('recharge', '官方代充')
ON CONFLICT (slug) DO NOTHING;

UPDATE products
SET status = 'UNPUBLISHED'
WHERE slug IN ('mock-api', 'sample-template');

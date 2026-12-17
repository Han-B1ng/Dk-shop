CREATE TABLE pricing_settings (
  id INT PRIMARY KEY CHECK (id = 1),
  default_mode VARCHAR(24) NOT NULL DEFAULT 'FIXED_MARKUP'
    CHECK (default_mode IN ('FIXED_MARKUP', 'PERCENT_MARKUP')),
  default_value NUMERIC(12, 2) NOT NULL DEFAULT 10.00 CHECK (default_value >= 0),
  min_markup NUMERIC(12, 2) NOT NULL DEFAULT 0.00 CHECK (min_markup >= 0),
  updated_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP
);

INSERT INTO pricing_settings(id, default_mode, default_value, min_markup)
VALUES (1, 'FIXED_MARKUP', 10.00, 0.00)
ON CONFLICT (id) DO NOTHING;

ALTER TABLE products
  ADD COLUMN price_rule_mode VARCHAR(24) NOT NULL DEFAULT 'INHERIT'
    CHECK (price_rule_mode IN ('INHERIT', 'FIXED_PRICE', 'FIXED_MARKUP', 'PERCENT_MARKUP')),
  ADD COLUMN price_rule_value NUMERIC(12, 2)
    CHECK (price_rule_value IS NULL OR price_rule_value >= 0);

ALTER TABLE product_skus
  ADD COLUMN base_price NUMERIC(12, 2)
    CHECK (base_price IS NULL OR base_price >= 0),
  ADD COLUMN price_rule_mode VARCHAR(24) NOT NULL DEFAULT 'INHERIT'
    CHECK (price_rule_mode IN ('INHERIT', 'FIXED_PRICE', 'FIXED_MARKUP', 'PERCENT_MARKUP')),
  ADD COLUMN price_rule_value NUMERIC(12, 2)
    CHECK (price_rule_value IS NULL OR price_rule_value >= 0);

UPDATE product_skus s
SET base_price = COALESCE(sp.reference_price, s.price)
FROM products p
LEFT JOIN supplier_products sp ON sp.product_id = p.id
WHERE s.product_id = p.id
  AND p.source_type = 'SUPPLIER'
  AND s.base_price IS NULL;

UPDATE products
SET price_rule_mode = 'FIXED_PRICE',
    price_rule_value = 125.00
WHERE slug = 'chatgpt-plus'
  AND source_type = 'SUPPLIER';

UPDATE product_skus s
SET price = CASE
  WHEN p.price_rule_mode = 'FIXED_PRICE' AND p.price_rule_value IS NOT NULL
    THEN ROUND(p.price_rule_value, 2)
  ELSE ROUND(COALESCE(s.base_price, sp.reference_price, s.price) + 10.00, 2)
END
FROM products p
LEFT JOIN supplier_products sp ON sp.product_id = p.id
WHERE s.product_id = p.id
  AND p.source_type = 'SUPPLIER';

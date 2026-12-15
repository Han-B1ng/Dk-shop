ALTER TABLE product_skus ADD COLUMN position_index INTEGER NOT NULL DEFAULT 0 CHECK (position_index >= 0);

CREATE TABLE users (
  id BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
  username VARCHAR(48) NOT NULL UNIQUE,
  password_hash VARCHAR(100) NOT NULL,
  role VARCHAR(24) NOT NULL CHECK (role IN ('ADMIN','USER')) DEFAULT 'USER',
  created_at TIMESTAMPTZ DEFAULT CURRENT_TIMESTAMP
);
CREATE TABLE categories (
  id BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
  slug VARCHAR(120) NOT NULL UNIQUE,
  name VARCHAR(80) NOT NULL UNIQUE
);
CREATE TABLE products (
  id BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
  category_id BIGINT NOT NULL,
  slug VARCHAR(120) NOT NULL UNIQUE,
  title VARCHAR(120) NOT NULL,
  summary VARCHAR(255) NOT NULL,
  icon_text VARCHAR(32),
  cover_image VARCHAR(512),
  delivery_note VARCHAR(255),
  description TEXT NOT NULL,
  extra_config JSONB NOT NULL DEFAULT '{}'::jsonb CHECK(jsonb_typeof(extra_config)='object'),
  source_type VARCHAR(24) NOT NULL CHECK (source_type IN ('SELF','SUPPLIER')),
  pricing_type VARCHAR(24) NOT NULL CHECK (pricing_type IN ('FIXED','COST_PLUS','CUSTOM','FREE')),
  delivery_type VARCHAR(24) NOT NULL CHECK (delivery_type IN ('CONTACT','MANUAL','API','DOWNLOAD','LICENSE_KEY')),
  status VARCHAR(24) NOT NULL CHECK (status IN ('DRAFT','PUBLISHED','UNPUBLISHED')) DEFAULT 'DRAFT',
  created_at TIMESTAMPTZ DEFAULT CURRENT_TIMESTAMP,
  FOREIGN KEY (category_id) REFERENCES categories(id)
);
CREATE INDEX products_status_idx ON products(status,id);
CREATE TABLE product_skus (
  id BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
  product_id BIGINT NOT NULL,
  name VARCHAR(100) NOT NULL,
  price NUMERIC(12,2) NOT NULL CHECK(price>=0),
  stock INT NOT NULL CHECK(stock>=0),
  UNIQUE(product_id,name),
  FOREIGN KEY(product_id) REFERENCES products(id) ON DELETE CASCADE
);
CREATE TABLE product_images (
  product_id BIGINT NOT NULL,
  position_index INT NOT NULL,
  url VARCHAR(512) NOT NULL,
  PRIMARY KEY(product_id,position_index),
  FOREIGN KEY(product_id) REFERENCES products(id) ON DELETE CASCADE
);
CREATE TABLE favorites (
  user_id BIGINT NOT NULL,
  product_id BIGINT NOT NULL,
  PRIMARY KEY(user_id,product_id),
  FOREIGN KEY(user_id) REFERENCES users(id) ON DELETE CASCADE,
  FOREIGN KEY(product_id) REFERENCES products(id) ON DELETE CASCADE
);
CREATE TABLE site_config (
  id INT PRIMARY KEY CHECK(id=1),
  name VARCHAR(80) NOT NULL,
  announcement VARCHAR(512) NOT NULL,
  telegram VARCHAR(255) NOT NULL,
  homepage VARCHAR(255) NOT NULL,
  wechat VARCHAR(80) NOT NULL,
  email VARCHAR(255) NOT NULL
);

-- Only sanitized request metadata belongs here. Never persist credentials or raw headers.
CREATE TABLE api_logs (
  id BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
  operation VARCHAR(120) NOT NULL,
  status_code INTEGER CHECK (status_code BETWEEN 100 AND 599),
  details JSONB NOT NULL DEFAULT '{}'::jsonb CHECK(jsonb_typeof(details)='object'),
  created_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP
);
CREATE INDEX api_logs_created_idx ON api_logs(created_at);

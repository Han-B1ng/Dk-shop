-- V12: Privacy-friendly daily traffic & product analytics + lightweight manual finance ledger

create table analytics_daily_pages (
  stat_date date not null,
  route_key varchar(64) not null,
  source_bucket varchar(32) not null,
  pv bigint not null default 0,
  primary key (stat_date, route_key, source_bucket)
);

create table analytics_daily_visitors (
  stat_date date not null,
  visitor_hash varchar(64) not null,
  source_bucket varchar(32) not null default 'direct',
  primary key (stat_date, visitor_hash)
);

create table analytics_daily_products (
  stat_date date not null,
  product_slug varchar(120) not null,
  product_title varchar(160) not null,
  views bigint not null default 0,
  inquiry_clicks bigint not null default 0,
  primary key (stat_date, product_slug)
);

create table finance_records (
  id bigint generated always as identity primary key,
  record_no varchar(32) not null unique,
  record_date date not null,
  record_type varchar(24) not null check (record_type in ('SALE_INCOME', 'REFUND', 'EXPENSE')),
  category varchar(32) not null check (category in ('AI_GOODS', 'RECHARGE', 'CUSTOM_SERVICE', 'DIGITAL_SELF', 'OTHER')),
  title varchar(160) not null,
  product_slug varchar(120),
  customer_contact varchar(160),
  revenue_amount numeric(12, 2) not null default 0 check (revenue_amount >= 0),
  cost_amount numeric(12, 2) not null default 0 check (cost_amount >= 0),
  fee_amount numeric(12, 2) not null default 0 check (fee_amount >= 0),
  net_profit numeric(12, 2) not null default 0,
  payment_method varchar(24) not null default 'WECHAT' check (payment_method in ('WECHAT', 'ALIPAY', 'USDT', 'BANK', 'OTHER')),
  note text,
  created_at timestamptz not null default current_timestamp,
  updated_at timestamptz not null default current_timestamp
);

create index finance_records_date_idx on finance_records(record_date desc, id desc);

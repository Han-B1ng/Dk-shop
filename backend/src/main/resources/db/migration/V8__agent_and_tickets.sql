CREATE TABLE support_sessions (
  id BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
  session_no UUID NOT NULL UNIQUE DEFAULT gen_random_uuid(),
  user_id BIGINT REFERENCES users(id) ON DELETE SET NULL,
  guest_token VARCHAR(64),
  title VARCHAR(120) NOT NULL DEFAULT '在线客服咨询',
  source_path VARCHAR(255),
  handoff_requested BOOLEAN NOT NULL DEFAULT FALSE,
  created_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
  updated_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP
);
CREATE INDEX support_sessions_user_idx ON support_sessions(user_id, updated_at DESC);
CREATE INDEX support_sessions_guest_idx ON support_sessions(guest_token, updated_at DESC);

CREATE TABLE support_messages (
  id BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
  session_id BIGINT NOT NULL REFERENCES support_sessions(id) ON DELETE CASCADE,
  role VARCHAR(16) NOT NULL CHECK (role IN ('USER','ASSISTANT','SYSTEM')),
  content TEXT NOT NULL,
  metadata JSONB NOT NULL DEFAULT '{}'::jsonb CHECK (jsonb_typeof(metadata) = 'object'),
  created_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP
);
CREATE INDEX support_messages_session_idx ON support_messages(session_id, id);

CREATE TABLE support_kb_articles (
  id BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
  slug VARCHAR(120) NOT NULL UNIQUE,
  title VARCHAR(160) NOT NULL,
  category VARCHAR(48) NOT NULL DEFAULT 'FAQ' CHECK (category IN ('FAQ','PURCHASE','AFTER_SALES','CUSTOM')),
  keywords VARCHAR(255) NOT NULL DEFAULT '',
  content TEXT NOT NULL,
  published BOOLEAN NOT NULL DEFAULT TRUE,
  sort_order INT NOT NULL DEFAULT 0,
  created_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
  updated_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP
);
CREATE INDEX support_kb_published_idx ON support_kb_articles(published, sort_order, id);

CREATE TABLE support_tickets (
  id BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
  ticket_no VARCHAR(32) NOT NULL UNIQUE,
  user_id BIGINT NOT NULL REFERENCES users(id) ON DELETE CASCADE,
  session_id BIGINT REFERENCES support_sessions(id) ON DELETE SET NULL,
  ticket_type VARCHAR(24) NOT NULL CHECK (ticket_type IN ('AFTER_SALES','TOPUP_REQUEST','CUSTOM_REQUEST','CONSULTATION')),
  status VARCHAR(24) NOT NULL CHECK (status IN ('OPEN','IN_PROGRESS','WAITING_USER','RESOLVED','CLOSED')) DEFAULT 'OPEN',
  priority VARCHAR(16) NOT NULL CHECK (priority IN ('LOW','NORMAL','HIGH')) DEFAULT 'NORMAL',
  subject VARCHAR(160) NOT NULL,
  product_slug VARCHAR(120),
  product_title VARCHAR(160),
  sku_name VARCHAR(100),
  contact_channel VARCHAR(32),
  contact_value VARCHAR(120),
  details TEXT NOT NULL,
  extra_data JSONB NOT NULL DEFAULT '{}'::jsonb CHECK (jsonb_typeof(extra_data) = 'object'),
  created_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
  updated_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP
);
CREATE INDEX support_tickets_user_idx ON support_tickets(user_id, updated_at DESC);
CREATE INDEX support_tickets_status_idx ON support_tickets(status, updated_at DESC);

CREATE TABLE support_ticket_replies (
  id BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
  ticket_id BIGINT NOT NULL REFERENCES support_tickets(id) ON DELETE CASCADE,
  author_role VARCHAR(16) NOT NULL CHECK (author_role IN ('USER','ADMIN','SYSTEM')),
  author_name VARCHAR(64) NOT NULL,
  content TEXT NOT NULL,
  created_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP
);
CREATE INDEX support_ticket_replies_ticket_idx ON support_ticket_replies(ticket_id, id);

INSERT INTO support_kb_articles (slug, title, category, keywords, content, published, sort_order) VALUES
(
  'purchase-and-payment-guide',
  '如何购买商品与私信付款',
  'PURCHASE',
  '购买,付款,怎么买,私信,支付,流程',
  '本商城当前采用「前台透明展示售价 + 私信沟通确认付款与交付」模式：1）您可在商城浏览商品与规格，或直接向智能客服询问对比；2）确认意向后，可提交代充/定制需求单生成工单编号，或直接通过 Telegram / 微信 / 邮箱联系店主；3）沟通确认规格与交付方式后完成付款并安排交付。',
  TRUE,
  10
),
(
  'topup-and-custom-request',
  '代充与定制服务需求提交流程',
  'CUSTOM',
  '代充,定制,充值,会员,需求单,工单',
  '如需 AI 会员代充、账号服务或个性化定制开发，建议先登录账号并在客服中心提交「代充需求」或「定制需求」工单，写明目标商品、规格/时长、期望联系方式与备注信息。系统会生成唯一需求单号（如 TK-2026xxxx），私信人工客服时附上单号可大幅加快核对与处理效率。',
  TRUE,
  20
),
(
  'after-sales-policy',
  '售后保障与问题处理说明',
  'AFTER_SALES',
  '售后,退款,质保,无法使用,异常,工单',
  '如交付后遇到账号异常、下载链接失效、配置问题或与描述不符，请登录账号提交「售后工单」，附上商品名称、规格、问题现象与截图说明。管理员会在工作时间内跟进排查，并根据商品交付说明与售后政策提供补发、协助排查或协商退款。',
  TRUE,
  30
),
(
  'contact-human-support',
  '如何转接人工客服',
  'FAQ',
  '人工,客服,联系,Telegram,微信,邮箱',
  '智能客服可随时为您查询已上架商品、比对规格报价、解答常见问题并整理需求单；如需人工报价、付款确认或复杂售后处理，只需回复「转人工」，系统将提供最新的 Telegram、微信与邮箱联系方式。',
  TRUE,
  40
);

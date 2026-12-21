-- V11: 6 primary brand/scenario categories + series grouping & taxonomy lock

ALTER TABLE categories
  ADD COLUMN IF NOT EXISTS sort_order INT NOT NULL DEFAULT 100,
  ADD COLUMN IF NOT EXISTS subtitle VARCHAR(160);

CREATE INDEX IF NOT EXISTS categories_sort_idx ON categories(sort_order, id);

ALTER TABLE products
  ADD COLUMN IF NOT EXISTS sort_order INT NOT NULL DEFAULT 100,
  ADD COLUMN IF NOT EXISTS fulfillment_tag VARCHAR(24) NOT NULL DEFAULT 'ACCOUNT',
  ADD COLUMN IF NOT EXISTS group_key VARCHAR(80),
  ADD COLUMN IF NOT EXISTS group_title VARCHAR(120),
  ADD COLUMN IF NOT EXISTS variant_label VARCHAR(120),
  ADD COLUMN IF NOT EXISTS taxonomy_locked BOOLEAN NOT NULL DEFAULT FALSE;

DO $$
BEGIN
  IF NOT EXISTS (
    SELECT 1 FROM pg_constraint WHERE conname = 'products_fulfillment_tag_check'
  ) THEN
    ALTER TABLE products
      ADD CONSTRAINT products_fulfillment_tag_check
      CHECK (fulfillment_tag IN ('RECHARGE', 'ACCOUNT', 'CODE_VERIFY', 'CUSTOM'));
  END IF;
END $$;

CREATE INDEX IF NOT EXISTS products_category_sort_idx ON products(category_id, status, sort_order, id);
CREATE INDEX IF NOT EXISTS products_group_key_idx ON products(group_key, status, sort_order, id)
  WHERE group_key IS NOT NULL;

-- Upsert the 6 primary categories with deterministic sort_order
INSERT INTO categories(slug, name, sort_order, subtitle) VALUES
  ('openai', 'ChatGPT / OpenAI', 10, 'Plus / Go / Pro 会员直充与大额额度'),
  ('coding-ai', 'Claude · Cursor · Grok', 20, 'AI 编程与多模型旗舰订阅'),
  ('gemini', 'Gemini · 反重力', 30, 'Gemini Pro / Ultra 与企业版订阅'),
  ('creative-office', '创作与办公订阅', 40, '可灵、HeyGen、剪映、Canva 与办公会员'),
  ('accounts', '谷歌邮箱与账号基建', 50, '精选 Gmail 邮箱、老号与海外实卡接码'),
  ('services', '自营定制开发', 60, '网站定制、接口自动化与 AI 助手开发')
ON CONFLICT (slug) DO UPDATE SET
  name = EXCLUDED.name,
  sort_order = EXCLUDED.sort_order,
  subtitle = EXCLUDED.subtitle;

-- Migrate existing unlocked products into the 6 primary categories
UPDATE products p
SET category_id = (
  SELECT id FROM categories WHERE slug = CASE
    WHEN p.source_type = 'SELF' OR p.pricing_type = 'CUSTOM' THEN 'services'
    WHEN lower(p.title || ' ' || p.slug) ~ '(gmail|谷歌邮箱|个人邮箱|普邮|专属邮箱|接码)' THEN 'accounts'
    WHEN lower(p.title || ' ' || p.slug) ~ '(chatgpt|gpt|codex|openai)' THEN 'openai'
    WHEN lower(p.title || ' ' || p.slug) ~ '(claude|cursor|grok|muse)' THEN 'coding-ai'
    WHEN lower(p.title || ' ' || p.slug) ~ '(gemini|反重力|antigravity)' THEN 'gemini'
    WHEN lower(p.title || ' ' || p.slug) ~ '(kling|可灵|heygen|capcut|剪映|canva|youtube|office|microsoft)' THEN 'creative-office'
    ELSE 'creative-office'
  END
)
WHERE NOT p.taxonomy_locked
  AND p.status = 'PUBLISHED';

-- Migrate any remaining ai-goods/recharge products (even draft/unpublished) so old buckets become empty
UPDATE products p
SET category_id = (
  SELECT id FROM categories WHERE slug = CASE
    WHEN p.source_type = 'SELF' OR p.pricing_type = 'CUSTOM' THEN 'services'
    WHEN lower(p.title || ' ' || p.slug) ~ '(gmail|谷歌邮箱|个人邮箱|普邮|专属邮箱|接码)' THEN 'accounts'
    WHEN lower(p.title || ' ' || p.slug) ~ '(chatgpt|gpt|codex|openai)' THEN 'openai'
    WHEN lower(p.title || ' ' || p.slug) ~ '(claude|cursor|grok|muse)' THEN 'coding-ai'
    WHEN lower(p.title || ' ' || p.slug) ~ '(gemini|反重力|antigravity)' THEN 'gemini'
    ELSE 'creative-office'
  END
)
WHERE p.category_id IN (SELECT id FROM categories WHERE slug IN ('ai-goods', 'recharge'));

-- Backfill fulfillment_tag for unlocked products
UPDATE products p
SET fulfillment_tag = CASE
  WHEN p.source_type = 'SELF' OR p.pricing_type = 'CUSTOM' THEN 'CUSTOM'
  WHEN lower(p.title || ' ' || p.slug) ~ '(接码|cdk|卡密|兑换码)' THEN 'CODE_VERIFY'
  WHEN lower(p.title) !~ '(成品账号|成品号)'
    AND lower(p.title || ' ' || p.summary) ~ '(直充|代充|官方充值|代开通|代开|代扫码|点数充值|自助充值|续费|充值|订阅到你账号)' THEN 'RECHARGE'
  ELSE 'ACCOUNT'
END
WHERE NOT p.taxonomy_locked;

-- Remove old empty categories so storefront pills stay clean
DELETE FROM categories c
WHERE c.slug IN ('ai-goods', 'recharge')
  AND NOT EXISTS (SELECT 1 FROM products p WHERE p.category_id = c.id);

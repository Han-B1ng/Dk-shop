INSERT INTO site_config(id, name, announcement, telegram, homepage, wechat, email)
VALUES (
  1,
  'Han_B1ng Shop',
  '当前展示自营服务与实时公开参考价，暂未开放在线付款，欢迎私信咨询',
  'https://t.me/HAN_B1NG',
  'https://hanb1ng.com/',
  '',
  'shop@hanb1ng.com'
);

INSERT INTO categories(slug, name) VALUES ('services', '定制服务');

INSERT INTO products(category_id, slug, title, summary, icon_text, description, delivery_note, source_type, pricing_type, delivery_type, status) VALUES
((SELECT id FROM categories WHERE slug = 'services'), 'custom-website-dev', '网站定制', '个人主页、作品集与品牌网站', '</>', '请提供网站用途、设计参考和预计上线日期。', '沟通后确认排期', 'SELF', 'CUSTOM', 'CONTACT', 'PUBLISHED'),
((SELECT id FROM categories WHERE slug = 'services'), 'automation', '接口与自动化', '打通工具，减少重复操作', '⇄', '请说明数据来源和希望自动完成的步骤，请勿发送密钥或密码。', '沟通后确认排期', 'SELF', 'CUSTOM', 'CONTACT', 'PUBLISHED'),
((SELECT id FROM categories WHERE slug = 'services'), 'agent', 'AI 助手定制', '知识库问答与客服工作流', '✦', '请提供常见问题和预期回答。', '沟通后确认排期', 'SELF', 'CUSTOM', 'CONTACT', 'PUBLISHED');

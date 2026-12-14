INSERT INTO site_config VALUES (1,'Han_B1ng Shop','本地示例 · 仅开放咨询，暂未开通在线交易','https://t.me/HAN_B1NG','https://hanb1ng.com/','','');
INSERT INTO categories(slug,name) VALUES ('services','定制服务'),('tools','数字工具');
INSERT INTO products(category_id,slug,title,summary,icon_text,description,delivery_note,source_type,pricing_type,delivery_type,status) VALUES
(1,'custom-website-dev','网站定制','个人主页、作品集与品牌网站','</>','请提供网站用途、设计参考和预计上线日期。','沟通后确认排期','SELF','CUSTOM','CONTACT','PUBLISHED'),
(1,'automation','接口与自动化','打通工具，减少重复操作','⇄','请说明数据来源和希望自动完成的步骤，请勿发送密钥或密码。','沟通后确认排期','SELF','CUSTOM','CONTACT','PUBLISHED'),
(1,'agent','AI 助手定制','知识库问答与客服工作流','✦','请提供常见问题和预期回答。','沟通后确认排期','SELF','CUSTOM','CONTACT','PUBLISHED'),
(2,'sample-template','示例模板','用于验证规格和库存','T','本地示例，无真实交付。','尚未开放下载','SELF','FIXED','DOWNLOAD','PUBLISHED'),
(2,'mock-api','模拟供应商商品','Mock · 未连接真实供应商','M','仅用于验证降级。',NULL,'SUPPLIER','COST_PLUS','API','PUBLISHED');
INSERT INTO product_skus(product_id,name,price,stock) VALUES (4,'基础版',9.90,3),(4,'完整版',19.90,0);

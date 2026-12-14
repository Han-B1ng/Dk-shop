# Han_B1ng 个人店铺

Node 22，运行 `node server.mjs` 后打开 http://127.0.0.1:4173 。公开目录缓存一分钟，商品标题和分类为人工选品，上架前需核对商品 ID、规格和授权。

商户在鸿宇后台启用 API 并配置运行机器的出口 IP 白名单。首次执行 `(umask 077; cp -n .env.example .env)`，在本地编辑 .env 填入商户 ID 和密钥。只读命令如下，最后一行用 items 返回的实际对接码替换 CODE，仅查询默认规格。

```
node --env-file=.env merchant.mjs connect
node --env-file=.env merchant.mjs items
node --env-file=.env merchant.mjs quote CODE 1
```

商户命令独立于网页。没有下单、收款或发货接口。

目标域名 https://shop.hanb1ng.com/ 。自营服务由 services.json 管理，复制一项并修改唯一字符串 id、标题、简介、详情与图标，保存后刷新即可。当前三项为待确认示例。自营咨询使用 Dk Connect 的 Telegram 链接，页面仅生成私信草稿。AI 选品由 server.mjs 的 picks 和 index.html 的 labels 配对配置。商户脚本须从已加入白名单的服务器运行。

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

## M0 / M1 后端开发环境

根目录 Node 原型仍可独立启动。新后端使用 Java 21、Maven、PostgreSQL 17 和 Flyway。数据库默认监听本机 15432，应用端口为 18080。以下命令适用于新建的本地 Compose 环境。已有实例占用该端口时请在独立环境文件中更换 SHOP_DB_PORT。保留原型的商户配置，勿将其复制到应用环境文件中。

```sh
mkdir -p .local
(umask 077; set -C; printf 'SHOP_DB_PASSWORD=%s\nSHOP_ADMIN_PASSWORD=%s\n' "$(openssl rand -hex 24)" "$(openssl rand -hex 24)" > .local/shop.env)
# 已有 .local/shop.env 时直接从这里开始
set -a
source .local/shop.env
set +a
docker compose --env-file .local/shop.env up -d --wait postgres
# 仅首次创建独立测试库
docker compose --env-file .local/shop.env exec -T postgres createdb -U shop shop_test
mvn -f backend/pom.xml clean verify
mvn -f backend/pom.xml spring-boot:run
```

首次启动自动建表并插入示例数据。设置 SHOP_ADMIN_PASSWORD 后仅在 admin 不存在时初始化管理员。测试固定使用 shop_test，测试事务回滚。开发环境地址为 [健康检查](http://127.0.0.1:18080/api/v1/health)、[Swagger UI](http://127.0.0.1:18080/swagger-ui/index.html) 和 [商品列表](http://127.0.0.1:18080/api/v1/products)。

金额字段 product_skus.price 使用 NUMERIC(12,2)。products.extra_config 与 api_logs.details 使用 JSONB，仅用于内部扩展配置和脱敏接口日志，不进入公开商品响应。当前仅预留日志表，尚无真实供应商调用。Compose 使用独立的 shop-pg17 数据卷，迁移脚本面向 PostgreSQL 空库，不导入旧原型数据。

## 商城与管理后台

在仓库根目录使用 Node.js 22.12+ 和 npm，后端启动后执行以下命令。两个开发服务各占一个终端，前端使用默认后端端口 18080。自定义端口时在两个终端导出相同的 SHOP_PORT。

```sh
npm ci
npm run generate  # 生成完整类型前，本地后端需设置 SHOP_SIMULATED_ORDERS=true 并重启，使用隔离开发库
npm run build     # 两个前端的类型检查及生产构建
npm run storefront
# 另一个终端
npm run admin
```

- [商城](http://127.0.0.1:5173/) 支持 /、/products、/products/:slug、/services、/favorites、/login、/register。默认暗色，主题保存为 hanb1ng_shop_theme。
- [管理后台](http://127.0.0.1:5174/admin/) 使用 admin 和首次启动时设置的 SHOP_ADMIN_PASSWORD 登录。通过「编辑 / 上下架」修改发布状态。示例商品和报价需核对后再使用。
- [接口清单](docs/API.md) · [表结构与 ER 图](docs/DATABASE.md) · [前端设计约定](docs/FRONTEND_DESIGN.md) · [交接清单](docs/M0-M1.md)

本地验证环境使用独立 PostgreSQL 17 实例。若本机已存在本项目的 .local/pgdata 和本地 PostgreSQL 二进制，可在仓库根目录用以下命令恢复该实例，跳过 Compose 建库步骤。不要同时在同一端口运行两份数据库。

```sh
.local/node_modules/@embedded-postgres/darwin-arm64/native/bin/pg_ctl -D "$PWD/.local/pgdata" -l "$PWD/.local/pg.log" -o '-h 127.0.0.1 -p 15432 -k /tmp' start
```

## M3 本地模拟交易

请使用独立的 PostgreSQL 17 开发库。启动后端前设置 `SHOP_SIMULATED_ORDERS=true` 启用模拟交易，并设置 `SHOP_SUPPLIER_SYNC_ON_STARTUP=false`，避免启动时同步商品。沿用上文的登录、CSRF 和前端代理配置。模拟订单会修改本地库存，联系方式、动态字段、交付说明和测试卡密会写入数据库。仅填写虚构信息，勿输入真实账号凭证或有效兑换码。

1. 在后台创建已发布、固定价格且有库存的测试商品，选择人工交付或文件下载。私信报价商品仍走咨询流程。
2. 普通用户登录后选择规格，确认订单，在收银台模拟付款。可先选支付失败，再继续付款。取消或超过 15 分钟未支付会释放预留库存。
3. 文件商品交付后从本人订单下载测试文件。人工商品由管理员在「模拟交易」中核验并填写测试交付内容。供应商超时场景需核对支付与交付两个状态，避免重复支付。

独立 HTTP 验收脚本会创建测试账户、商品和订单。仅在一次性本地库和专用服务上运行，使用该服务初始化时的 SHOP_ADMIN_PASSWORD，显式传入其端口。脚本保留测试记录以便查验。

```sh
M3_DISPOSABLE=yes SHOP_PORT=28089 node scripts/m3-smoke.mjs
```

详见 [交易接口](docs/API.md#M3) 和 [交易数据表](docs/DATABASE.md#M3)。此阶段没有真实支付、供应商采购或退款。

## M4-A 公开展示与邮箱账户

本地测试邮箱时使用独立开发库，设置 `SHOP_EMAIL_AUTH_ENABLED=true`、`SHOP_SIMULATED_ORDERS=false`、`SHOP_SUPPLIER_SYNC_ON_STARTUP=false`。把 `SHOP_MAIL_HOST`、`SHOP_MAIL_PORT`、`SHOP_MAIL_FROM` 指向本地测试邮件服务，并设置测试用的 `SHOP_ADMIN_EMAIL`。默认启用 STARTTLS。不要把生产 SMTP 凭据放入项目。管理员邮箱登录与普通注册分别使用不同用途的验证码。

生产使用 [部署手册](docs/DEPLOYMENT.md) 中的独立镜像与新数据库。正式发信、商品和服务上架、协议审核、域名切流、外部告警都需要单独核验。生产没有模拟收银台。用下列只读检查验证本地生产容器的前台、后台、接口与会话设置。

```sh
node scripts/m4a-check.mjs http://127.0.0.1:18180
```

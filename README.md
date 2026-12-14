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
npm run generate  # 后端接口变更时重新生成已纳入版本管理的类型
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

# shopbiuix 生产部署

生产域名为 `shop.hanb1ng.com`。宿主 Caddy 负责 HTTPS，并将该站转发到 `127.0.0.1:18180`。同一个 Web 镜像提供顾客站 `/`、管理站 `/admin/` 和同源 API `/api/`。Compose 项目名固定为 `shopbiuix-prod`。Java 21 后端和 PostgreSQL 17 在专用内网上通信，后端通过应用桥接网络连接 SMTP 与只读公开商品目录。数据库写入 `shopbiuix-prod_pg17`。当前生产只开放目录、公开参考价展示、咨询及相应管理功能，模拟订单、在线付款与商户自动采购关闭。

## 首次准备

1. 准备 amd64 Linux、Docker Engine、Compose v2（支持 `up --wait`）、systemd、Bash、GNU tar/coreutils、`flock`、`jq`、`curl` 和挂载 Caddy 站点的权限。核对 `18180` 未被占用，确认同机服务的内存和磁盘余量。应用的三个容器合计配置 704 MiB 内存上限，恢复演练再使用最多 256 MiB，宿主、其他服务和镜像磁盘占用需另计。
2. 建立专用用户 `shopdeploy`，授予 Docker 访问权限。Docker 组拥有等同宿主 root 的权限。将 `/opt/shopbiuix/bin` 及其上级目录交由 root 管理，并将 `infra/ops/common.sh`、`receive-release`、`backup.sh`、`verify-restore.sh`、`probe.sh`、`alert.sh` 安装到 `bin`。脚本权限设为 `0755`。在同一文件系统创建仅 `shopdeploy` 可写的 `shared`、`releases`（`0700`）。私有 GHCR 包使用 `shopdeploy` 自己的只读 Registry 登录，确保有读取两个包的权限。
3. 以 `infra/prod/production.env.example` 为模板，用宿主侧安全方式创建 `/opt/shopbiuix/shared/production.env`，属主 `shopdeploy`、权限 `0600`。填入官方 PostgreSQL 17 的镜像标签和摘要，例如格式 `postgres:17@sha256:<64 位十六进制摘要>`。为数据库和管理员使用独立密码。管理员密码至少 12 字符且最多 72 UTF-8 字节。填写管理员邮箱、SMTP 主机和发件地址，并按服务商要求填写 SMTP 认证。默认使用 587 和 STARTTLS。465 隐式 TLS 可用 `SHOP_MAIL_SSL=true`。可通过 `openssl rand -hex 32` 生成稳定的 `SHOP_AUTH_CODE_KEY`，用于跨应用重启保留未过期的验证码。对含 `$` 等特殊字符的密码按 Compose env-file 的单引号语法填写。数据库初始化后，修改变量需要配合数据库密码轮换。
4. 将发布公钥加入 `shopdeploy` 的 `authorized_keys`，使用选项 `restrict,command="/opt/shopbiuix/bin/receive-release"`。在 GitHub 创建名为 `production` 的 Environment，限制部署分支为 `main`，设置必需审核人、禁止自审，并确认当前仓库套餐支持这些规则。完成配置后再运行发布工作流。Environment 变量为 `SHOP_SSH_HOST`、`SHOP_SSH_USER=shopdeploy`、可选 `SHOP_SSH_PORT`（默认 22）。Environment secrets 为 `SHOP_SSH_PRIVATE_KEY`、`SHOP_SSH_KNOWN_HOSTS`。从可信渠道核验 SSH 主机公钥。Actions runner 必须能访问该 SSH 地址。
5. 北京 ECS 原飞书专用 Caddy 已停用，常规 Caddy 服务此前处于禁用状态。不要直接启用遗留的主配置。先核实网卡地址，商城片段默认绑定 172.27.32.147，可通过 Caddy 进程环境变量 SHOP_BIND_IP 调整，避免占用 Tailscale 地址。首次发布并通过回环探测后，将 `infra/caddy/shop.hanb1ng.com.caddy` 复制到宿主现有站点导入目录。若宿主暂无导入规则，由管理员在原有配置中添加一条独立的 `import` 指令。确保 Caddy 运行用户可写 `/var/log/caddy`，检查 DNS 和证书验证所需的入口。用实际主 Caddyfile 执行 `caddy validate --adapter caddyfile --config /etc/caddy/Caddyfile`，验证成功后按实际服务状态启动独立实例或重载已运行的实例。
6. 从外部访问 `https://shop.hanb1ng.com/`、`/admin/` 和 `/api/v1/site/config`，确认 HTTPS、管理站和读库接口正常。检查 `/api/v1/site/simulated-orders` 返回 `false`，核对商品列表。以 `admin` 登录后台配置生产目录，仅上架已核验的真实商品或服务。管理员用 `admin`、初始密码和管理员邮箱收到的验证码登录。上线验收还需验证顾客注册和密码找回能收到邮件。

生产镜像使用自己的 Flyway V2 迁移创建必需的站点配置（预置官方 Telegram 与 `shop@hanb1ng.com` 联系入口）及 3 项自营定制服务，排除开发 V2 的测试商品（`sample-template`、`mock-api`），两套迁移历史不可混用。应使用新的生产卷开始，并审核所有新增迁移是否包含模拟交易数据。生产后端默认开启只读公开参考价同步（`SHOP_SUPPLIER_SYNC_ON_STARTUP=true`），不传入商户采购凭证，所有商品均关闭在线付款，仅支持私信咨询。

## 构建、发布与回滚

- **构建。** PR 和 main 先在 PostgreSQL 17 上运行后端测试，成功后构建两个镜像。合入 `main` 后发布同一提交的两个 amd64 镜像到 GHCR，并上传含 Compose 和摘要清单的 Actions artifact。保留活跃及回滚版本的 GHCR 摘要，清理包版本前先核对生产主机的版本目录。
- **发布。** 在 GitHub 手动运行 **Release production**，分支选 `main`，选择 `deploy`，填写完整提交 SHA 和该次成功的 **Build production images** 运行 ID。工作流核对产物所属分支、事件、仓库和提交，经过 `production` 环境审核后，将发布包传给宿主。宿主验证配置、拉取摘要镜像、在切换前备份已有数据库，并等待各容器和 API 探测通过。健康版本由 `/opt/shopbiuix/shared/current` 记录。
- **回滚。** 在同一工作流选择 `rollback` 并填入主机 `releases/` 已保留的目标提交 SHA。也可由主机管理员以 `shopdeploy` 执行 `/opt/shopbiuix/bin/receive-release rollback <完整 SHA>`。应用和 Web 镜像按该版本摘要切换。相同 SHA 绑定首次接收的 Compose 和摘要，重复构建若产生不同摘要会被拒绝。
- **故障处置。** 发布与回滚可能短暂中断。新版本启动或探测失败时尝试恢复前一应用版本，失败时停用 Web 入口以便排查。GitHub 该次操作仍标为失败。回滚保留 PostgreSQL 卷和已运行的 Flyway 迁移。合并迁移前确认旧版本可读写新模式。若迁移不兼容，应用回滚可能失败，应保留现场，先在隔离环境验证备份和修复方案，再择窗恢复。数据库大版本升级需要独立流程。

## 备份、恢复演练与告警

首次发布和 HTTPS 验收后，管理员将 `infra/ops/systemd/` 内的服务和定时器安装到 `/etc/systemd/system/`，运行 `systemctl daemon-reload`，然后启用 `shopbiuix-backup.timer`、`shopbiuix-restore-check.timer`、`shopbiuix-probe.timer`。可用 `systemctl list-timers 'shopbiuix-*'` 检查计划。

- 备份每天北京时间 03:15 运行，切换版本前也会保存一次 PostgreSQL 自定义格式逻辑备份。归档检查通过后才保存在 `/opt/shopbiuix/shared/backups/`，保留约 14 天。备份包含账号和业务数据，按生产数据保护，并复制到受控的异机存储以覆盖整机故障。
- 每周日北京时间 04:15，在完全无网络的临时 PostgreSQL 容器中恢复最新归档，核验生产迁移、管理员、站点配置及交易数据约束，随后清理临时容器和匿名卷。可通过 `systemctl start shopbiuix-backup.service` 与 `systemctl start shopbiuix-restore-check.service` 主动演练，或以 `shopdeploy` 运行 `/opt/shopbiuix/bin/verify-restore.sh <归档路径>` 验证指定备份。
- 公网探测每五分钟检查 HTTPS 双站、API 存活、站点读库和模拟交易关闭状态，连续三次失败后告警。备份和恢复服务失败也触发同一告警服务。告警默认写入 journal。要接收远程通知，由管理员创建 root 所有、`0600` 的 `/etc/shopbiuix/alert.env`，填写 `SHOP_ALERT_WEBHOOK_URL`（HTTPS，接收 JSON `{"text":"..."}`），并人工核验通知到达。宿主整体离线需要外部探针。
- Docker 本地日志每服务最多保留三个 10 MiB 文件。Caddy 访问日志按 10 MiB 滚动并保留最多五个历史文件，最长七天。使用 `journalctl -u 'shopbiuix-*'` 查看运维任务和告警。

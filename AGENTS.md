# AGENTS.md — Han_B1ng Shop 协作与算力调度规范

本文件由所有 AI Agent（Antigravity / Neon / Codex / Claude 等）进入仓库时自动加载并严格遵守。

## 1. 算力优先卸载原则：尽可能使用联想主机（`Han-LEGION`）

只要联想 Windows 主机 **`Han-LEGION`** 在线可达，**重型计算、容器构建与全栈联调一律优先放到联想机器执行**，避免占用本机 Mac 内存、CPU 或依赖跨架构模拟编译：

- **连接方式**：
  - 优先使用本机已配置的 Tailscale SSH 免密直连：`ssh -b <Mac_Tailscale_IP> han-legion`（目标 Tailscale IP：`100.126.120.16`，当前 Mac Tailscale IP 可由 `ifconfig | awk '/inet 100\./{print $2; exit}'` 获取，如 `100.113.133.12`），可绕过本机 Surge 代理对 `100.64.0.0/10` 网段的拦截及 Windows T3 沙箱弹窗。
  - 联想工作目录：`D:\ai-code\shopbiuix`。
- **优先交由 `Han-LEGION` 执行的任务**：
  1. **生产 Docker 镜像构建（`linux/amd64` 原生架构）**：`Han-LEGION` 为原生 `x86_64/amd64` 架构，构建 `infra/prod/backend.Dockerfile` 与 `infra/prod/web.Dockerfile`（并推送 GHCR 摘要镜像 `ghcr.io/han-b1ng/shopbiuix-{backend,web}`）优先在 `Han-LEGION` 上完成，无需在 ARM Mac 上做跨平台 QEMU 模拟，也无需排队等待 GitHub Actions 云端 Runner。
  2. **重型测试与全栈预览环境**：PostgreSQL 17 集成测试（`mvn test`）、前后端联调预览服务（`18080` / `5173` / `5174`）优先在 `Han-LEGION` 拉起；Mac 端如需浏览器访问，建立本地 SSH 隧道（如 `-L 127.0.0.1:15173:127.0.0.1:5173`）直连即可。
  3. 测试结束后，若用户不再需要预览环境，及时清理 `Han-LEGION` 上的临时商城测试进程以释放资源（切勿误杀其他无关进程）。

## 2. 多 Agent 分工与控额度规范

- **主线程职责**：负责架构把关、视觉体验验收与决策对齐，**不直接在主线程堆砌耗时构建或反复轮询命令**。
- **执行委派与档位**：具体开发、测试、构建与部署一步委派给子线程（如 `Gemini 4 Neon` 或 `GPT-6.2 Sol`），推理档位默认使用 **`medium`（中档）**，严格节省额度；多条互不依赖的大功能线可使用独立 Git `worktree` 并行推进。

## 3. 生产环境（北京 ECS）与安全红线

- **线上节点**：阿里云北京 ECS（Tailscale `100.108.98.120`，公网域名 `https://shop.hanb1ng.com` 经 Cloudflare Tunnel `--protocol http2` 穿透至本机回环 `127.0.0.1:18180`，不开放公网 80/443 未备案域名直连）。
- **标准发布流**：代码合入 `main` → 由 **`Han-LEGION`**（优先）或 GitHub Actions 构建 `linux/amd64` 镜像推送到 GHCR 生成 `sha256` 摘要清单（`compose.yaml` + `images.env`）→ 通过 `/opt/shopbiuix/bin/receive-release deploy <40位SHA>` 滚动切换并执行 `backup.sh` + `verify-restore.sh` 校验。
- **密钥与交易隔离**：
  - 严禁在任何终端、日志或对话中打印 `.env`、`.local/`、`production.env` 中的密码、API Key 或 Token 明文；采集新密钥一律调用 `request_secret`。
  - 未经负责人明确下令开启前，线上生产环境始终保持 `SHOP_SIMULATED_ORDERS=false`、`SHOP_PAYMENT_ENABLED=false`、`SHOP_PROCUREMENT_ENABLED=false`。

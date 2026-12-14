# Han_B1ng Shop — 用户端（Storefront）视觉规范与体验设计蓝图

> 适用范围：`apps/storefront`（`https://shop.hanb1ng.com` 用户端前台）  
> 品牌基准：个人主页 Dk Connect（`/Users/han_b1ng/Han_B1ng/code/aicode/about-me`）与现有原型（`/Users/han_b1ng/Han_B1ng/code/aicode/shopbiuix/index.html`）  
> 职责边界：`apps/admin` 采用 Element Plus 快速构建运营后台；**`apps/storefront` 严禁引入 Element Plus 等后台重组件库**，统一采用 `Tailwind CSS + CSS Variables` 实现品牌级定制视觉。

---

## 一、设计定位与核心原则

1. **家族化品牌延续**：用户在 `hanb1ng.com` 与 `shop.hanb1ng.com` 之间切换时，应感受到同一套工业金属与极简展陈气质，而非传统电商或廉价发卡网模板。
2. **双主题原生支持（Dark + Light）**：
   - **暗色模式（默认，`data-theme="dark"`）**：曜石黑底 + 拉丝钛金属质感 + 微弱顶部高光内描边（Obsidian & Brushed Titanium）。
   - **亮色模式（`data-theme="light"`）**：暖石纸白底 + 阳极氧化铝卡片层次 + 纯白高光内缘（Warm Stone & Anodized Aluminum）。
3. **去促销噪点，强化履约信任**：不使用高饱和红黄促销贴纸；通过**等宽字体编号、精确的交付方式微标（Badge）、清晰的规格矩阵与售后边界说明**建立个人商业平台的专业信任感。
4. **优雅降级**：第三方供应商接口超时、未认证或触发最低利润保护时，仅对应商品退化为「暂未开放购买 / 私信咨询」状态，自营服务与整站浏览体验不受任何影响。

---

## 二、双主题 Design Tokens 规范

以下 CSS 变量直接对齐 Dk Connect（`about-me/src/styles/base.css`），作为 `apps/storefront/src/styles/tokens.css` 的唯一真实来源，并映射进 Tailwind 主题配置：

```css
:root,
:root[data-theme="dark"] {
  color-scheme: dark;

  /* 基础表面与背景 */
  --bg: #0b0c0e;
  --surface: #121316;
  --surface-elevated: #17191e;
  --card-top: #26282e;
  --card-bottom: #14151a;

  /* 文本层级 */
  --text: #f0f0f2;
  --muted: #96979e;
  --faint: #64666e;

  /* 描边、玻璃态与光影 */
  --line: #ffffff14;
  --line-strong: #ffffff28;
  --glass: #ffffff04;
  --glass-hover: #ffffff09;
  --rim-light: #ffffff24;
  --shadow: #00000080;
  --halo: #ffffff0a;

  /* 主行动按钮（高对比反色） */
  --button: #e8e8eb;
  --button-text: #191a1d;
  --button-hover: #ffffff;

  /* 金属光泽渐变 */
  --metal: linear-gradient(
    135deg,
    #fafafa 3%,
    #b2b4bc 28%,
    #f0f0f2 40%,
    #6f727d 54%,
    #d3d5db 70%,
    #fafafa 83%,
    #858995
  );

  /* 商城扩展语义色（低饱和度、高可读性） */
  --status-instant: #34d399;        /* 自动发货 / 即时交付 */
  --status-instant-bg: #34d39914;
  --status-manual: #fbbf24;         /* 人工交付 / 需确认 */
  --status-manual-bg: #fbbf2414;
  --status-custom: #a5b4fc;         /* 私信定制 */
  --status-custom-bg: #a5b4fc14;
  --status-disabled: #71717a;       /* 暂不可售 */
  --status-danger: #f87171;         /* 表单错误 / 异常提示 */
}

:root[data-theme="light"] {
  color-scheme: light;

  /* 基础表面与背景（暖石展陈调） */
  --bg: #f3f2ef;
  --surface: #faf9f7;
  --surface-elevated: #ffffff;
  --card-top: #f2f3f5;
  --card-bottom: #dcdde2;

  /* 文本层级 */
  --text: #232429;
  --muted: #666970;
  --faint: #747780;

  /* 描边、玻璃态与光影 */
  --line: #16171b15;
  --line-strong: #16171b2b;
  --glass: #ffffff66;
  --glass-hover: #ffffffbf;
  --rim-light: #ffffffcc;
  --shadow: #2629351f;
  --halo: #ffffff;

  /* 主行动按钮 */
  --button: #24262b;
  --button-text: #fafafa;
  --button-hover: #111215;

  /* 金属光泽渐变 */
  --metal: linear-gradient(
    135deg,
    #ffffff 3%,
    #6b6e7b 28%,
    #d7d9e0 40%,
    #4b4f5c 54%,
    #a4a7b5 70%,
    #fdfdfd 83%,
    #747783
  );

  /* 商城扩展语义色（亮底加深以保证 WCAG AA 对比度） */
  --status-instant: #059669;
  --status-instant-bg: #05966912;
  --status-manual: #b45309;
  --status-manual-bg: #b4530912;
  --status-custom: #4338ca;
  --status-custom-bg: #4338ca12;
  --status-disabled: #71717a;
  --status-danger: #dc2626;
}
```

### 主题切换约定
- 状态挂载在 `<html data-theme="dark | light">`。
- 本地存储键名：`hanb1ng_shop_theme`，默认初始值为 `dark`（与 `hanb1ng.com` 默认态一致）。
- 在 `index.html` `<head>` 内置一段极简同步脚本读取 `localStorage` 设置 `data-theme`，**消除首屏白闪/黑闪（FOUC）**。

---

## 三、版式、栅格与标志性视觉语言

1. **字体体系**：
   - 正文与标题：`Inter, -apple-system, BlinkMacSystemFont, "Segoe UI", "PingFang SC", "Microsoft YaHei", sans-serif`
   - 价格、订单号、章节序号、代码符号图标：`JetBrains Mono, ui-monospace, SFMono-Regular, Menlo, monospace`（开启 `font-variant-numeric: tabular-nums` 保证价格对齐）。
2. **容器尺度（延续 Dk Connect）**：
   - 桌面端：`width: min(1180px, calc(100% - 112px))`
   - 平板端（`<= 1050px`）：`calc(100% - 64px)`，商品网格由 3 列切为 2 列
   - 移动端（`<= 680px`）：`calc(100% - 36px)`，商品网格切为 1 列
3. **标志性结构元素**：
   - **吸顶导航栏（Topbar）**：初始高度 `96px`，滚动后收缩为 `72px` 并带背景模糊（`backdrop-filter: blur(14px)`）与 `1px solid var(--line)` 底边线；右侧集成「商品 / 服务 / 收藏 / 明暗主题切换按钮 / 登录或用户入口 / 个人主页 `↗`」。
   - **通栏章节分割线（Full-bleed Section Bar）**：借鉴 Dk Connect 的 `.section-bar`，采用 `100vw` 细线横穿视口，内容区左对齐放置等宽章节索引（如 `01 / FEATURED SERVICES`、`02 / DIGITAL & AI CATALOG`）。
   - **材质卡片（Tactile Card）**：圆角 `20px`（外层 Hero 为 `26px`，按钮/输入框为 `12px`），悬浮时轻微上浮 `translateY(-3px)`、描边提亮至 `var(--line-strong)`，带微妙顶部内高光 `inset 0 1px 0 var(--rim-light)`。

---

## 四、M1 路由规划与页面交互设计（独立详情路由）

首期（M1）采用 **独立商品详情路由**，确保每件商品与每项定制服务都有独立可分享、可被搜索引擎收录的固定 URL。

| 路由路径 | 页面名称 | 访问权限 | 核心布局与交互要求 |
|---|---|---|---|
| `/` | 商城首页 | 公开 | 1. 品牌 Hero 区（个人头像、`H` 金属立体几何图形、主定位文案、「定制咨询」与「浏览目录」双入口）<br>2. `01 / 自营服务精选`（突出核心技术服务）<br>3. `02 / 热门商品与工具`（分类快捷胶囊 + 搜索 + 商品卡片网格）<br>4. 底部信任说明与 `hanb1ng.com` 个人联系矩阵入口 |
| `/products` | 全部商品列表 | 公开 | 顶部筛选工具栏（分类 Tab、交付方式筛选、关键词实时/回车搜索、价格/最新排序），所有筛选条件同步到 URL Query（如 `?category=ai&sort=price_asc&q=plus`），支持空状态一键重置与骨架屏加载 |
| `/products/:slug` | **独立商品详情页** | 公开 | **桌面端双栏布局（左 7 : 右 5 粘性栏）**：<br>• **左栏**：返回面包屑、主图画廊（无图商品渲染高质感大号符号/金属铭牌舞台）、图文/Markdown 详情介绍、交付流程时间轴、售后与退款规则<br>• **右栏（Sticky 决策卡）**：来源与交付微标、商品标题与一句话摘要、动态价格区、**SKU 规格选择器**、收藏按钮、根据商品类型动态渲染的主 CTA 区 |
| `/services` | 定制服务与联系页 | 公开 | 展示全部 `CUSTOM` / `MANUAL` 类自营技术服务、合作流程（4 步可视化说明），以及复用自 Dk Connect 的官方联系方式卡片（Telegram `@HAN_B1NG` 带预填上下文直达、微信号一键复制 Toast 反馈、邮箱） |
| `/favorites` | 我的收藏 | 公开/登录联动 | 已登录用户读写后端收藏接口；未登录点击收藏时引导轻量登录（或保留本地收藏并在登录后提示合并） |
| `/login`、`/register` | 登录 / 注册页 | 公开 | 极简居中单卡片设计，支持 `?redirect=/products/xxx` 登录成功后无缝跳回原商品详情页 |

> **移动端详情页体验优化**：在 `<= 768px` 屏幕下，`/products/:slug` 的主行动栏（当前选中规格价格 + 收藏图标 + 主购买/私信按钮）固定吸底（Sticky Bottom Action Bar，兼容 iOS `env(safe-area-inset-bottom)`），避免长详情滚动后找不到操作入口。

---

## 五、多商品模型的四态视觉表达矩阵

后端将 `source_type`、`pricing_type`、`delivery_type` 解耦后，前端必须把技术枚举翻译为用户零门槛理解的视觉预期：

| 业务组合 | 典型商品 | 卡片左上微标（Badge） | 价格区表达 | 列表卡片副操作 / 详情页主 CTA |
|---|---|---|---|---|
| **自动交付可售态**<br>`FIXED` / `COST_PLUS`<br>+ `DOWNLOAD` / `LICENSE_KEY` / `API` | PPT 模板、激活码、已授权 AI 订阅 | 绿点微标：`即时交付` 或 `自动发货` | 等宽醒目数字：`¥139.00`（多规格显示 `¥39 起`） | 详情页主按钮：**「立即购买」**（M1 阶段交易未开启前可优雅显示「即将开放购买 · 先联系我」或进入 M3 下单流） |
| **人工履约可售态**<br>`FIXED` + `MANUAL` | Spring Boot 部署、环境配置 | 琥珀微标：`人工交付` | 等宽数字：`¥199.00` + 时效小字 | 详情页主按钮：**「预约服务 / 立即下单」**，下方固定提示预计响应周期 |
| **私信定制报价态**<br>`CUSTOM` + `CONTACT` | 个人主页开发、AI Agent 定制 | 靛蓝微标：`定制服务` | 文案型价格：`按需求报价`（或参考起步区间） | 详情页不显示库存，主按钮：**「Telegram 私信咨询 ↗」** + 次按钮 **「复制微信 / 查看合作说明」**（自动拼接当前服务名称到打招呼文案） |
| **免费领取态**<br>`FREE` + `DOWNLOAD` | 开源项目模板、学习资料 | 冷白微标：`开源 / 免费` | `免费获取` | 主按钮：**「免费获取」** |
| **暂不可售 / 降级态**<br>`purchasable = false` | 供应商未完成授权、库存为 0、成本保护熔断 | 石板灰微标：`暂未开放` 或 `补货中` | 若有参考价标 `参考价 ¥xxx`，否则标 `暂不可售` | 按钮置为次级描边态：**「暂不可售（可私信咨询）」**，绝不报红错或白屏 |

---

## 六、对 M0 + M1 后端接口与工程结构的协同约束（供执行 AI 遵循）

为了让前后端联调零返工，执行 AI 在搭建 M0 + M1 时请遵循以下约定：

1. **商品表与 VO 建议补充的展示字段**：
   - `slug`（`VARCHAR(120) UNIQUE NOT NULL`）：用于独立详情路由 `/products/:slug`（如 `chatgpt-plus`、`custom-website-dev`），接口同时支持按 `slug` 获取公开商品详情。
   - `summary`（`VARCHAR(255)`）：商品卡片与详情页标题下方的一句话简介。
   - `icon_text`（`VARCHAR(32)`，可空）：无封面图时用于渲染几何/代码符号卡片（如 `</>`、`⇄`、`✦`、`G`）。
   - `cover_image`（`VARCHAR(512)`，可空）：列表主封面图 URL（与 `product_images` 明细图配合）。
   - `delivery_note`（`VARCHAR(255)`，可空）：向用户展示的交付说明（如“付款后自动发卡”“工作日 12 小时内人工对接”）。
2. **公开商品接口必须屏蔽敏感成本并输出语义化可售态**：
   - 用户端 VO **严禁返回** `cost_price`、加价公式、供应商编码或供应商内部 ID。
   - 用户端商品列表与详情 VO 统一返回：
     - `purchasable`（`Boolean`）：当前是否可直接购买。
     - `unavailableReason`（`String`，可空）：不可购买时的前端友好说明（如 `"该商品暂未开放直购，欢迎私信咨询"`、`"库存不足"`）。
3. **联系方式公开配置接口**：
   - 提供公开只读接口（如 `GET /api/v1/site/config` 或 `/api/v1/public/settings`），返回商城名称、公告、Telegram 链接、微信号、邮箱、个人主页链接，默认种子数据对齐 `hanb1ng.com`（Telegram `https://t.me/HAN_B1NG`、主页 `https://hanb1ng.com/`）。
4. **`apps/storefront` 前端工程约束**：
   - 技术栈：`Vue 3 + TypeScript + Vite + Vue Router + Pinia + Tailwind CSS`。
   - **不安装 Element Plus**（仅 `apps/admin` 安装 Element Plus）。
   - 保留根目录现有原型文件（可按规划归档至 `prototypes/` 或保持原位说明），不破坏现有 `.env`。

export interface ServiceGuide {
  tagline: string;
  timeline: string;
  pricingHint: string;
  scenarios: string[];
  deliverables: string[];
  prepareItems: string[];
  inquiryPrompt: string[];
}

export const serviceGuides: Record<string, ServiceGuide> = {
  "custom-website-dev": {
    tagline: "面向个人开发者、独立创作者与轻量团队的品牌官网、作品集及业务展示站。",
    timeline: "通常 5–14 个工作日（视页面与交互复杂度）",
    pricingHint: "按页面数量与交互功能评估，确认方案后一口价",
    scenarios: [
      "个人主页、简历作品集或独立工作室展示站",
      "SaaS / 独立产品落地页、文档站与预约咨询入口",
      "含轻量后台内容管理、多语言或暗色主题的品牌官网",
    ],
    deliverables: [
      "完整可维护的前后端源码与仓库交付",
      "桌面端与移动端自适应界面（支持明暗主题与基础 SEO）",
      "上线部署协助、域名 HTTPS 配置说明与 14 天缺陷免费修复",
    ],
    prepareItems: [
      "网站目标与核心栏目清单（如首页、案例、关于、联系）",
      "1–3 个喜欢的风格参考链接或现有品牌素材",
      "期望上线时间与是否已有域名/服务器",
    ],
    inquiryPrompt: [
      "服务类型：网站定制",
      "使用场景：（如个人主页 / 产品官网 / 作品集）",
      "参考样例：",
      "期望上线时间：",
    ],
  },
  automation: {
    tagline: "将重复的表单、通知、数据同步与第三方接口串成稳定可追踪的自动化链路。",
    timeline: "通常 3–10 个工作日",
    pricingHint: "按接入系统数量与异常处理复杂度评估",
    scenarios: [
      "跨平台数据同步、定时报表汇总与异常告警推送（飞书 / Telegram / 邮件）",
      "Webhook 与第三方开放 API 对接、数据清洗与自动归档",
      "面向个人或小团队的轻量脚本工具、CLI 与后台任务面板",
    ],
    deliverables: [
      "清晰可读的自动化脚本 / 服务源码与环境变量模板",
      "失败重试、日志记录与敏感凭证隔离机制（不硬编码密钥）",
      "本地及服务器部署文档、日常运维说明与 14 天联调支持",
    ],
    prepareItems: [
      "涉及的工具/平台名称与希望触发的条件（定时或事件触发）",
      "输入输出数据样例（请先脱敏，切勿提前发送密钥或密码）",
      "运行环境偏好（自有服务器、云函数或本地定时任务）",
    ],
    inquiryPrompt: [
      "服务类型：接口与自动化",
      "需要打通的工具/平台：",
      "期望自动完成的步骤：",
      "期望交付时间：",
    ],
  },
  agent: {
    tagline: "围绕真实业务知识库与工作流打造可控、可审计的 AI 助手与问答工具。",
    timeline: "通常 5–14 个工作日",
    pricingHint: "按知识库规模、模型接入与前端交互范围评估",
    scenarios: [
      "基于自有文档、FAQ 或产品手册的知识库问答助手",
      "售前咨询分流、工单信息收集与多轮对话引导工作流",
      "内部效率 Copilot：文档摘要、结构化提取与多模型路由",
    ],
    deliverables: [
      "完整工作流 / 应用源码、Prompt 模板与知识库导入脚本",
      "上下文边界控制、引用溯源与基础限流/防滥用策略",
      "模型 API 切换说明、上线部署指引与 14 天调优支持",
    ],
    prepareItems: [
      "典型高频问题与期望回答风格（如严谨文档风或简洁客服风）",
      "知识资料格式（Markdown / PDF / 网页 / 飞书文档等）",
      "接入渠道（独立网页、嵌入现有站点或即时通讯机器人）",
    ],
    inquiryPrompt: [
      "服务类型：AI 助手定制",
      "应用场景：（如知识库问答 / 客服引导 / 文档处理）",
      "现有资料形态与接入渠道：",
      "期望交付时间：",
    ],
  },
};

export const serviceWorkflowSteps = [
  {
    title: "沟通需求",
    note: "发来使用场景、参考样例与期望上线时间，先确认是否适合当前方案。",
  },
  {
    title: "确认方案与报价",
    note: "明确功能范围、交付物清单、排期节点与固定报价，无隐性增项。",
  },
  {
    title: "分阶段开发演示",
    note: "按关键里程碑提供可预览版本，及时同步进度并收敛细节。",
  },
  {
    title: "验收交付与支持",
    note: "移交源码与部署说明，确认验收后提供约定周期内的缺陷修复支持。",
  },
];

export function getServiceGuide(slug?: string): ServiceGuide | undefined {
  return slug ? serviceGuides[slug] : undefined;
}

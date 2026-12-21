import { useRouter } from "vue-router";
import { defineStore } from "pinia";
import { computed, ref } from "vue";
import {
  ApiError,
  orders,
  payments,
  api,
  profile,
  config,
  categories,
  message,
  type Models,
  type PaymentChannelStatus,
  type Product,
} from "@shop/api-client";
import type { CheckoutDraft } from "./order-flow";

export const useShop = defineStore("shop", () => {
  const site = ref<Models["Site"]>();
  const user = ref<Models["Profile"]>({});
  const groups = ref<Models["Category"][]>([]);
  const error = ref("");
  const toast = ref("");
  const saving = ref(new Set<string>());
  const simulatedOrders = ref(false);
  const paymentChannels = ref<PaymentChannelStatus[]>([]);
  const realPaymentsEnabled = computed(() =>
    paymentChannels.value.some((c) => c.enabled),
  );
  const checkout = ref<CheckoutDraft>();
  let timer: number | undefined;
  function notify(text: string) {
    window.clearTimeout(timer);
    toast.value = text;
    timer = window.setTimeout(() => (toast.value = ""), 2600);
  }
  async function copy(text: string, label: string) {
    try {
      await navigator.clipboard.writeText(text);
      notify(label + "已复制");
    } catch {
      notify("复制失败，请手动复制" + label);
    }
  }
  const announcement = computed(() => {
    const configured = site.value?.announcement?.trim();
    const isLocalPlaceholder =
      !configured ||
      configured === "本地示例 · 仅开放咨询，暂未开通在线交易";
    if (realPaymentsEnabled.value) {
      return isLocalPlaceholder
        ? "在线收款已开启，支持扫码支付与人工核验。"
        : configured;
    }
    if (!simulatedOrders.value) {
      return isLocalPlaceholder
        ? "精选 AI 数字订阅与自营技术服务 · 支持私信确认规格、实时报价与定制需求"
        : configured;
    }
    return isLocalPlaceholder
      ? "本地模拟交易 · 仅使用测试信息，不扣款、不实际发货"
      : configured;
  });
  let initialization: Promise<void> | undefined;
  function init() {
    return (initialization ??= (async () => {
      const results = await Promise.allSettled([
        config().then((value) => (site.value = value)),
        profile().then((value) => (user.value = value)),
        categories().then((value) => (groups.value = value)),
        orders.enabled().then((value) => (simulatedOrders.value = value)),
        payments.channels().then((value) => (paymentChannels.value = value)),
      ]);
      const failed = results.find((result) => result.status === "rejected");
      error.value = failed ? message(failed.reason) : "";
      if (failed) initialization = undefined;
    })());
  }
  function clearSession() {
    user.value = { emailAuthEnabled: user.value.emailAuthEnabled };
    checkout.value = undefined;
  }
  async function logout() {
    await api.POST("/api/v1/auth/logout");
    clearSession();
    notify("已退出登录");
  }
  function contact(title: string) {
    const url = new URL(site.value?.telegram || "https://t.me/HAN_B1NG");
    url.searchParams.set("text", "你好，我想咨询「" + title + "」。");
    return url.href;
  }
  return {
    site,
    announcement,
    user,
    groups,
    error,
    init,
    logout,
    clearSession,
    contact,
    toast,
    notify,
    copy,
    saving,
    checkout,
    simulatedOrders,
    paymentChannels,
    realPaymentsEnabled,
  };
});
export const deliveries = {
  CONTACT: "私信咨询",
  MANUAL: "人工交付",
  API: "自动发货",
  DOWNLOAD: "下载交付",
  LICENSE_KEY: "卡密交付",
};
export const fulfillmentTags = {
  RECHARGE: "官方直充",
  ACCOUNT: "成品账号",
  CODE_VERIFY: "卡密接码",
  CUSTOM: "定制开发",
} as const;
export function fulfillmentLabel(tag?: string | null) {
  if (!tag) return "";
  return fulfillmentTags[tag as keyof typeof fulfillmentTags] || "";
}
export function isSeriesCard(p: Product) {
  return (p.seriesCount ?? 1) > 1;
}
export function seriesPrice(p: Product, simulatedOrders = true) {
  if (p.pricingType === "CUSTOM") return "按需求报价";
  const min = p.seriesMinPrice;
  const max = p.seriesMaxPrice;
  if (min == null) return price(p, undefined, simulatedOrders);
  const prefix = simulatedOrders && p.purchasable ? "" : "参考价 ";
  if (max != null && max > min) {
    return `${prefix}¥${min.toFixed(2)} 起`;
  }
  return `${prefix}¥${min.toFixed(2)}`;
}
export function visibleProduct(p: Product, simulatedOrders: boolean) {
  return (
    simulatedOrders ||
    (!["sample-template", "mock-api", "api-smoke"].includes(p.slug) &&
      !p.slug.startsWith("m3-"))
  );
}

const BRAND_NORMALIZATIONS: [RegExp, string][] = [
  [/\bchatgpt\b/gi, "ChatGPT"],
  [/\bopenai\b/gi, "OpenAI"],
  [/\bclaude\b/gi, "Claude"],
  [/\bgemini\b/gi, "Gemini"],
  [/\bmidjourney\b/gi, "Midjourney"],
  [/\bperplexity\b/gi, "Perplexity"],
  [/\bcursor\b/gi, "Cursor"],
  [/\bgrok\b/gi, "Grok"],
  [/\bcanva\b/gi, "Canva"],
  [/\bcapcut\b/gi, "CapCut"],
  [/\byoutube\b/gi, "YouTube"],
  [/\bheygen\b/gi, "HeyGen"],
  [/\bkling\b/gi, "Kling"],
  [/\bmicrosoft\b/gi, "Microsoft"],
  [/\bgoogle\b/gi, "Google"],
  [/\bplus\b/gi, "Plus"],
  [/\bpro\b/gi, "Pro"],
  [/\bmax\b/gi, "Max"],
  [/\bteam\b/gi, "Team"],
  [/\bpremium\b/gi, "Premium"],
  [/\bulrta\b/gi, "Ultra"],
  [/\bultra\b/gi, "Ultra"],
  [/\bcodex\b/gi, "Codex"],
  [/chatgpt\s*的\s*codex/gi, "ChatGPT Codex"],
];

function cleanSupplierTitle(raw: string) {
  let text = raw
    .replace(/^[\p{Extended_Pictographic}\p{So}\uFE0F\u200D\s]+/gu, "")
    .replace(/【已升级[^】]*】/g, " ")
    .replace(/[以已]迭代\s*[|｜/·—-]*/g, " ")
    .replace(/嫌贵的话买.*$/g, " ")
    .replace(
      /24\s*小时自动|现货秒发|官方直充|自助充值|自动发货|自动发卡|即时交付|官方代充|官方充值|官方|秒发|直充|代充|充值|包售后|全网最低/g,
      " ",
    )
    .replace(/【\s*】|\(\s*\)|（\s*）|\[\s*\]/g, " ")
    .replace(/[\s/·|｜—-]+$/g, "")
    .replace(/^[\s/·|｜—-]+/g, "")
    .replace(/\s*([/|｜·—-])\s*\1+/g, " $1 ")
    .replace(/\s{2,}/g, " ")
    .trim();

  for (const [pattern, label] of BRAND_NORMALIZATIONS) {
    text = text.replace(pattern, label);
  }
  return text || "数字商品";
}

function detectSupplierBrand(p: Product) {
  const fromAttr = p.attributes?.find((a) => a.label === "适用品牌")?.value;
  if (fromAttr && fromAttr !== "数字服务") return fromAttr;
  const text = `${p.title} ${p.slug}`.toLowerCase();
  if (text.includes("chatgpt") || text.includes("gpt") || text.includes("codex"))
    return "ChatGPT / OpenAI";
  if (text.includes("claude")) return "Claude";
  if (text.includes("gemini")) return "Gemini";
  if (text.includes("cursor")) return "Cursor";
  if (text.includes("grok")) return "Grok";
  if (text.includes("midjourney")) return "Midjourney";
  if (text.includes("perplexity")) return "Perplexity";
  if (text.includes("kling") || text.includes("可灵")) return "可灵 AI";
  if (text.includes("canva")) return "Canva";
  if (text.includes("capcut") || text.includes("剪映")) return "CapCut";
  if (text.includes("youtube") || text.includes("油管")) return "YouTube";
  if (text.includes("heygen")) return "HeyGen";
  if (text.includes("microsoft") || text.includes("office")) return "Microsoft 365";
  if (text.includes("google") || text.includes("谷歌")) return "Google";
  return "";
}

function detectSupplierPeriod(p: Product) {
  const fromAttr = p.attributes?.find((a) => a.label === "规格周期")?.value;
  if (fromAttr && fromAttr !== "标准规格") return fromAttr;
  const text = p.title.toLowerCase();
  if (/年费|年卡|12\s*个月|1年/.test(text)) return "年卡 / 12 个月";
  if (/季卡|3\s*个月/.test(text)) return "季卡 / 3 个月";
  if (/月卡|月费|一个月|1\s*个月|30\s*天/.test(text)) return "月卡 / 30 天";
  if (/点数|额度|美刀|接码|扫码/.test(text)) return "按次 / 额度";
  return "";
}

export function categoryLabel(
  category: Models["Category"],
  simulatedOrders: boolean,
) {
  if (!simulatedOrders && category.slug === "recharge") return "账号与订阅";
  if (category.slug === "ai-goods" && category.name === "AI 商品")
    return "AI 数字商品";
  if (category.slug === "services" && category.name === "定制服务")
    return "自营技术服务";
  return category.name;
}

export function productTitle(p: Product, simulatedOrders: boolean) {
  if (simulatedOrders || p.sourceType !== "SUPPLIER") return p.title;
  return cleanSupplierTitle(p.title);
}

export function productSummary(p: Product, simulatedOrders: boolean) {
  if (simulatedOrders || p.sourceType !== "SUPPLIER") return p.summary;
  const brand = detectSupplierBrand(p);
  const period = detectSupplierPeriod(p);
  const parts = [brand, period].filter(Boolean);
  if (parts.length) {
    return `${parts.join(" · ")} · 支持私信确认当前规格与报价`;
  }
  return "第三方数字订阅 · 支持私信确认当前规格、适用条件与报价";
}

export function productDisplayAttributes(
  p: Product,
  simulatedOrders: boolean,
) {
  if (simulatedOrders || p.sourceType === "SELF") {
    return p.attributes || [];
  }
  const attrs: { label: string; value: string }[] = [];
  const brand = detectSupplierBrand(p);
  const period = detectSupplierPeriod(p);
  if (brand) attrs.push({ label: "适用品牌", value: brand });
  if (period) attrs.push({ label: "规格周期", value: period });
  attrs.push({ label: "报价方式", value: "实时公开参考价" });
  attrs.push({ label: "确认方式", value: "私信核对后安排" });
  return attrs;
}

export function price(p: Product, index?: number, simulatedOrders = true) {
  if (p.pricingType === "CUSTOM") return "按需求报价";
  if (simulatedOrders && p.pricingType === "FREE" && p.purchasable)
    return "免费获取";
  if (!p.skus.length) return simulatedOrders ? "暂未开放购买" : "咨询报价";
  const value =
    index === undefined
      ? Math.min(...p.skus.map((s) => s.price))
      : p.skus[index].price;
  return (
    (simulatedOrders && p.purchasable ? "" : "参考价 ") +
    "¥" +
    value.toFixed(2) +
    (index === undefined && p.skus.length > 1 ? " 起" : "")
  );
}

export function useFavorite() {
  const shop = useShop();
  const router = useRouter();
  function login() {
    return router.push({
      name: "login",
      query: { redirect: router.currentRoute.value.fullPath },
    });
  }
  return async (p: Product) => {
    if (!shop.user.username) return login();
    if (shop.saving.has(p.slug)) return;
    shop.saving.add(p.slug);
    const params = { path: { slug: p.slug } };
    try {
      if (p.favorite) await api.DELETE("/api/v1/favorites/{slug}", { params });
      else await api.PUT("/api/v1/favorites/{slug}", { params });
      p.favorite = !p.favorite;
      shop.notify(p.favorite ? "已加入收藏" : "已取消收藏");
    } catch (e) {
      if (e instanceof ApiError && e.status === 401) {
        shop.clearSession();
        return login();
      }
      shop.notify(message(e));
    } finally {
      shop.saving.delete(p.slug);
    }
  };
}

export function statusBadge(p: Product) {
  if (p.pricingType === "CUSTOM")
    return { text: "定制服务", color: "var(--status-custom)" };
  if (!p.purchasable)
    return { text: "暂未开放", color: "var(--status-disabled)" };
  if (p.pricingType === "FREE")
    return { text: "免费获取", color: "var(--text)" };
  return {
    text: deliveries[p.deliveryType],
    color:
      p.deliveryType === "MANUAL" || p.deliveryType === "CONTACT"
        ? "var(--status-manual)"
        : "var(--status-instant)",
  };
}

export function syncTime(iso: string) {
  const date = new Date(iso);
  const pad = (n: number) => String(n).padStart(2, "0");
  return `${date.getFullYear()}-${pad(date.getMonth() + 1)}-${pad(date.getDate())} ${pad(date.getHours())}:${pad(date.getMinutes())}`;
}

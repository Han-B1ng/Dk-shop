import { useRouter } from "vue-router";
import { defineStore } from "pinia";
import { computed, ref } from "vue";
import {
  ApiError,
  orders,
  api,
  profile,
  config,
  categories,
  message,
  type Models,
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
    if (!simulatedOrders.value)
      return "商城开放商品展示与私信咨询，暂未开通在线交易。";
    const configured = site.value?.announcement;
    return configured === "本地示例 · 仅开放咨询，暂未开通在线交易"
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
  };
});
export const deliveries = {
  CONTACT: "私信咨询",
  MANUAL: "人工交付",
  API: "自动发货",
  DOWNLOAD: "下载交付",
  LICENSE_KEY: "卡密交付",
};
export function visibleProduct(p: Product, simulatedOrders: boolean) {
  return (
    simulatedOrders ||
    (!["sample-template", "mock-api", "api-smoke"].includes(p.slug) &&
      !p.slug.startsWith("m3-"))
  );
}

export function productTitle(p: Product, simulatedOrders: boolean) {
  if (simulatedOrders || p.sourceType !== "SUPPLIER") return p.title;
  return (
    p.title
      .replace(
        /官方|自动发货|自动发卡|即时交付|秒发|自助充值|充值|直充|代充/g,
        "",
      )
      .trim() || "数字商品"
  );
}

export function productSummary(p: Product, simulatedOrders: boolean) {
  return !simulatedOrders && p.sourceType === "SUPPLIER"
    ? "第三方数字商品 · 可私信了解规格与报价"
    : p.summary;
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

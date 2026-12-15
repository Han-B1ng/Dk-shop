import { useRouter } from "vue-router";
import { defineStore } from "pinia";
import { ref } from "vue";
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
  let ready = false;
  async function init() {
    if (ready) return;
    try {
      [site.value, user.value, groups.value, simulatedOrders.value] = await Promise.all([
        config(),
        profile(),
        categories(),
        orders.enabled(),
      ]);
      if (simulatedOrders.value && site.value.announcement === "本地示例 · 仅开放咨询，暂未开通在线交易") {
        site.value.announcement = "本地模拟交易 · 仅使用测试信息，不扣款、不实际发货";
      }
      ready = true;
      error.value = "";
    } catch (e) {
      error.value = message(e);
    }
  }
  async function logout() {
    await api.POST("/api/v1/auth/logout");
    user.value = {};
    checkout.value = undefined;
    notify("已退出登录");
  }
  function contact(title: string) {
    return (
      site.value?.telegram +
      "?text=" +
      encodeURIComponent("你好，我想咨询「" + title + "」。")
    );
  }
  return {
    site,
    user,
    groups,
    error,
    init,
    logout,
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
export function price(p: Product, index?: number) {
  if (p.pricingType === "CUSTOM") return "按需求报价";
  if (p.pricingType === "FREE" && p.purchasable) return "免费获取";
  if (!p.skus.length) return "暂未开放购买";
  const value =
    index === undefined
      ? Math.min(...p.skus.map((s) => s.price))
      : p.skus[index].price;
  return (
    (p.purchasable ? "" : "参考价 ") +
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
        shop.user = {};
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

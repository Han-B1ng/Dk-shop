import { defineStore } from "pinia";
import { ref } from "vue";
import { api, profile, config, categories, message, type Models, type Product } from "@shop/api-client";

export const useShop = defineStore("shop", () => {
  const site = ref<Models["Site"]>();
  const user = ref<Models["Profile"]>({});
  const groups = ref<Models["Category"][]>([]);
  const error = ref("");
  let ready = false;
  async function init() {
    if (ready) return;
    try {
      [site.value, user.value, groups.value] = await Promise.all([config(), profile(), categories()]);
      ready = true;
      error.value = "";
    } catch (e) {
      error.value = message(e);
    }
  }
  async function logout() {
    await api.POST("/api/v1/auth/logout");
    location.assign("/");
  }
  function contact(title: string) {
    return site.value?.telegram + "?text=" + encodeURIComponent("你好，我想咨询「" + title + "」。");
  }
  return { site, user, groups, error, init, logout, contact };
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
  if (!p.skus.length) return "暂未开放购买";
  if (p.pricingType === "FREE") return "免费获取";
  const value = index === undefined ? Math.min(...p.skus.map((s) => s.price)) : p.skus[index].price;
  return (
    (p.purchasable ? "" : "参考价 ") +
    "¥" +
    value.toFixed(2) +
    (index === undefined && p.skus.length > 1 ? " 起" : "")
  );
}

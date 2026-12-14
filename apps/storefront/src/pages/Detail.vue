<script setup lang="ts">
import { ref, onMounted, computed } from "vue";
import { useRoute, useRouter } from "vue-router";
import { api, read, message, ApiError, type Product } from "@shop/api-client";
import { useShop, price, deliveries } from "../shop";
const route = useRoute(),
  router = useRouter(),
  shop = useShop();
const p = ref<Product>(),
  error = ref(""),
  index = ref(0),
  saving = ref(false);
const params = { path: { slug: String(route.params.slug) } };
const sku = computed(() => p.value?.skus[index.value]);
onMounted(async () => {
  try {
    const data = await read(api.GET("/api/v1/products/{slug}", { params }));
    p.value = data;
    index.value = Math.max(
      0,
      data.skus.findIndex((s) => s.stock > 0),
    );
  } catch (e) {
    error.value = message(e);
  }
});
function login() {
  return router.push({ name: "login", query: { redirect: route.fullPath } });
}
async function toggle() {
  if (!p.value || saving.value) return;
  if (!shop.user.username) return login();
  saving.value = true;
  error.value = "";
  try {
    if (p.value.favorite) await api.DELETE("/api/v1/favorites/{slug}", { params });
    else await api.PUT("/api/v1/favorites/{slug}", { params });
    p.value.favorite = !p.value.favorite;
  } catch (e) {
    if (e instanceof ApiError && e.status === 401) return login();
    error.value = message(e);
  } finally {
    saving.value = false;
  }
}
</script>
<template>
  <RouterLink to="/products">← 全部商品</RouterLink>
  <p v-if="error" role="alert">{{ error }}</p>
  <div v-if="p" class="mt-6 grid items-start gap-6 pb-24 md:grid-cols-12 md:pb-0">
    <section class="space-y-5 md:col-span-7">
      <div class="panel grid min-h-56 place-items-center">
        <img v-if="p.coverImage" :src="p.coverImage" :alt="p.title" class="max-h-96" />
        <span v-else class="mark font-mono text-7xl">{{ p.iconText || "H" }}</span>
      </div>
      <p class="whitespace-pre-wrap">{{ p.description }}</p>
      <img v-for="(src, i) in p.images" :key="i" :src="src" alt="商品详情图" class="rounded-xl" />
      <h2>交付与售后</h2>
      <p>{{ p.deliveryNote || "联系确认交付安排" }}。请在合作前确认验收范围和退款条件。</p>
    </section>
    <aside class="panel space-y-5 md:sticky md:top-28 md:col-span-5">
      <p class="text-sm text-muted">
        {{ p.sourceType === "SELF" ? "自营" : "第三方" }} · {{ deliveries[p.deliveryType] }}
      </p>
      <h1>{{ p.title }}</h1>
      <p>{{ p.summary }}</p>
      <select v-if="p.skus.length" v-model="index" aria-label="商品规格">
        <option v-for="(s, i) in p.skus" :key="i" :value="i">
          {{ s.name }}{{ s.stock ? "" : " · 缺货" }}
        </option>
      </select>
      <p v-if="p.unavailableReason || !sku?.stock" class="text-muted">
        {{ p.unavailableReason || "库存不足" }}
      </p>
      <div
        class="fixed inset-x-0 bottom-0 flex flex-wrap items-center gap-2 border-t border-line bg-panel p-3 pb-[calc(12px+env(safe-area-inset-bottom))] md:static md:p-0 md:pt-4"
      >
        <span class="mr-auto font-mono">{{ price(p, sku ? index : undefined) }}</span>
        <button :disabled="saving" @click="toggle">{{ p.favorite ? "取消收藏" : "收藏商品" }}</button>
        <a
          v-if="shop.site"
          class="action primary"
          :href="shop.contact([p.title, sku?.name].filter(Boolean).join(' · '))"
          >{{ p.purchasable && sku?.stock ? "即将开放购买 · 先咨询" : "私信咨询 ↗" }}</a
        >
      </div>
      <RouterLink class="block text-sm text-muted" to="/services">查看合作说明</RouterLink>
    </aside>
  </div>
  <p v-else-if="!error">加载中…</p>
</template>

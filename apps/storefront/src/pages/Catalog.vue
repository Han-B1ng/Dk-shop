<script setup lang="ts">
import { ref, watch, computed } from "vue";
import { useRoute, useRouter } from "vue-router";
import {
  api,
  read,
  products,
  message,
  type Query,
  type Models,
  type Product,
  ApiError,
} from "@shop/api-client";
import { useShop, deliveries } from "../shop";
import Cards from "../components/Cards.vue";
const shop = useShop(),
  route = useRoute(),
  router = useRouter();
const home = route.name === "home",
  services = route.name === "services",
  favorites = route.name === "favorites";
const result = ref<Models["Page"]>(),
  featured = ref<Product[]>([]);
const busy = ref(true),
  error = ref(""),
  copied = ref("");
const q = ref(""),
  category = ref(""),
  delivery = ref<Query["delivery"] | "">(""),
  sort = ref<Query["sort"]>("latest");
const page = computed(() => Math.max(1, Math.floor(Number(route.query.page) || 1)));
function filter(next = 1) {
  router.push({
    path: home ? "/products" : route.path,
    query: {
      q: q.value.trim() || undefined,
      category: category.value || undefined,
      delivery: delivery.value || undefined,
      sort: sort.value === "latest" ? undefined : sort.value,
      page: next === 1 ? undefined : next,
    },
  });
}
async function copy() {
  try {
    await navigator.clipboard.writeText(shop.site!.wechat);
    copied.value = "微信号已复制";
  } catch {
    copied.value = "请手动复制微信号";
  }
}
watch(
  () => route.fullPath,
  async (_, __, cleanup) => {
    let current = true;
    cleanup(() => (current = false));
    q.value = String(route.query.q || "");
    category.value = String(route.query.category || "");
    delivery.value = String(route.query.delivery || "") as typeof delivery.value;
    sort.value = (route.query.sort || "latest") as Query["sort"];
    busy.value = true;
    error.value = "";
    const paging = { page: page.value, size: home ? 6 : 12 };
    try {
      const [data, picks] = await Promise.all([
        favorites
          ? read(api.GET("/api/v1/favorites", { params: { query: paging } }))
          : products({
              ...paging,
              services,
              q: q.value,
              category: category.value,
              sort: sort.value,
              delivery: delivery.value || undefined,
            }),
        home ? products({ services: true, size: 3 }) : undefined,
      ]);
      if (current) {
        result.value = data;
        featured.value = picks?.items || [];
      }
    } catch (e) {
      if (!current) return;
      if (e instanceof ApiError && e.status === 401)
        router.replace({ name: "login", query: { redirect: route.fullPath } });
      else error.value = message(e);
    } finally {
      if (current) busy.value = false;
    }
  },
  { immediate: true },
);
</script>
<template>
  <section v-if="home" class="panel flex items-center justify-between">
    <div class="space-y-5">
      <img src="/avatar.jpg" alt="" class="size-14 rounded-full" />
      <h1>网站开发与自动化服务</h1>
      <p class="text-muted">从个人主页到 AI 助手，按你的工作方式定制。</p>
      <div class="flex flex-wrap gap-3">
        <RouterLink class="action primary" to="/services">定制咨询</RouterLink
        ><RouterLink class="action" to="/products">浏览目录</RouterLink>
      </div>
    </div>
    <span class="mark hidden text-9xl sm:block" aria-hidden="true">H</span>
  </section>
  <template v-if="home && featured.length"
    ><h2>01 / 自营服务精选</h2>
    <Cards :items="featured"
  /></template>
  <h2 v-if="home">02 / 商品与工具</h2>
  <h1 v-else>{{ favorites ? "我的收藏" : services ? "定制服务" : "全部商品" }}</h1>
  <form v-if="!services && !favorites" class="flex flex-wrap gap-2" @submit.prevent="filter()">
    <input v-model="q" type="search" maxlength="120" placeholder="搜索商品" aria-label="搜索商品" />
    <select v-model="category" aria-label="分类" @change="filter()">
      <option value="">全部分类</option>
      <option v-for="c in shop.groups" :key="c.id" :value="c.slug">{{ c.name }}</option>
    </select>
    <select v-model="delivery" aria-label="交付方式" @change="filter()">
      <option value="">全部交付方式</option>
      <option v-for="(label, key) in deliveries" :key="key" :value="key">{{ label }}</option>
    </select>
    <select v-model="sort" aria-label="排序" @change="filter()">
      <option value="latest">最新上架</option>
      <option value="price_asc">价格从低到高</option>
      <option value="price_desc">价格从高到低</option>
    </select>
    <button class="primary">搜索</button>
  </form>
  <div v-if="busy" class="grid-list animate-pulse" aria-label="加载中">
    <div v-for="i in 3" :key="i" class="panel h-48"></div>
  </div>
  <p v-else-if="error" role="alert">{{ error }} <RouterLink to="/products">重置</RouterLink></p>
  <template v-else-if="result">
    <Cards v-if="result.items.length" :items="result.items" />
    <p v-else>
      {{ favorites ? "还没有收藏的商品" : "没有匹配的商品" }}
      <RouterLink class="underline" to="/products">查看全部商品</RouterLink>
    </p>
    <div v-if="!home && (page > 1 || result.total > result.size)" class="flex items-center gap-3">
      <button :disabled="page <= 1" @click="filter(page - 1)">上一页</button>{{ page }} /
      {{ Math.ceil(result.total / result.size) }}
      <button :disabled="page * result.size >= result.total" @click="filter(page + 1)">下一页</button>
    </div>
  </template>
  <section v-if="services && shop.site" class="panel space-y-4">
    <h2>合作流程</h2>
    <p>说明需求 → 确认范围与报价 → 排期实施 → 验收交付</p>
    <div class="flex flex-wrap items-center gap-3">
      <a class="action primary" :href="shop.contact('定制服务')">Telegram 咨询 ↗</a>
      <button v-if="shop.site.wechat" @click="copy">复制微信 {{ shop.site.wechat }}</button
      ><span role="status">{{ copied }}</span>
      <a v-if="shop.site.email" :href="'mailto:' + shop.site.email">{{ shop.site.email }}</a>
    </div>
  </section>
</template>

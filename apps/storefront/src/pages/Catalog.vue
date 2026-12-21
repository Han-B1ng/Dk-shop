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
import { useShop, deliveries, visibleProduct, categoryLabel } from "../shop";
import { serviceWorkflowSteps } from "../services-content";
import Icon from "../components/Icon.vue";
import ChapterHeading from "../components/ChapterHeading.vue";
import ServiceContacts from "../components/ServiceContacts.vue";
import ServiceRequestBox from "../components/ServiceRequestBox.vue";
import FeaturedCarousel from "../components/FeaturedCarousel.vue";
import Cards from "../components/Cards.vue";
const shop = useShop(),
  route = useRoute(),
  router = useRouter();
const home = route.name === "home",
  services = route.name === "services",
  favorites = route.name === "favorites";
const rawResult = ref<Models["Page"]>(),
  rawServicePicks = ref<Product[]>([]),
  rawFeatured = ref<Product[]>([]);
const catalogView = computed(() => {
  if (!rawResult.value) {
    return { result: undefined, featured: [] as Product[], servicePicks: [] as Product[] };
  }
  const visible = (p: Product) => visibleProduct(p, shop.simulatedOrders);
  const items = rawResult.value.items.filter(visible);
  // Share favorite state wherever a product appears on the homepage.
  const byId = new Map(items.map((p) => [p.id, p]));
  function shared(p: Product) {
    if (!byId.has(p.id)) byId.set(p.id, p);
    return byId.get(p.id)!;
  }
  return {
    result: { ...rawResult.value, items },
    featured: rawFeatured.value.filter(visible).map(shared),
    servicePicks: rawServicePicks.value.filter(visible).map(shared),
  };
});
const result = computed(() => catalogView.value.result);
const featured = computed(() => catalogView.value.featured);
const servicePicks = computed(() => catalogView.value.servicePicks);
const priority = ["ai-goods", "recharge", "services"];
const rank = (slug: string) =>
  priority.includes(slug) ? priority.indexOf(slug) : priority.length;
const groups = computed(() =>
  [...shop.groups].sort((a, b) => rank(a.slug) - rank(b.slug)),
);
const busy = ref(true),
  error = ref("");
const q = ref(""),
  category = ref(""),
  delivery = ref<Query["delivery"] | "">(""),
  sort = ref<Query["sort"]>("latest");
const page = computed(() =>
  Math.max(1, Math.floor(Number(route.query.page) || 1)),
);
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
const filtered = computed(() =>
  Boolean(
    category.value ||
    delivery.value ||
    route.query.q ||
    sort.value !== "latest",
  ),
);
const steps = serviceWorkflowSteps;
function choose(slug: string) {
  category.value = slug;
  filter();
}
const refresh = ref(0);
if (favorites) {
  watch(
    () => ({
      data: result.value,
      count: result.value?.items.filter((item) => item.favorite).length,
    }),
    ({ data, count }, previous) => {
      if (
        busy.value ||
        data !== previous.data ||
        count === undefined ||
        previous.count === undefined ||
        count >= previous.count
      )
        return;
      if (!count && page.value > 1) filter(page.value - 1);
      else refresh.value++;
    },
  );
}
watch(
  [() => route.fullPath, refresh],
  async (_, __, cleanup) => {
    let current = true;
    cleanup(() => (current = false));
    q.value = String(route.query.q || "");
    category.value = String(route.query.category || "");
    delivery.value = shop.simulatedOrders
      ? (String(route.query.delivery || "") as typeof delivery.value)
      : "";
    sort.value = (route.query.sort || "latest") as Query["sort"];
    busy.value = true;
    error.value = "";
    const paging = { page: page.value, size: 12 };
    try {
      const [data, picks, custom] = await Promise.all([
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
        home ? products({ featured: true, size: 6 }) : undefined,
        home ? products({ services: true, size: 3 }) : undefined,
      ]);
      if (current) {
        rawResult.value = data;
        rawFeatured.value = picks?.items || [];
        rawServicePicks.value = custom?.items || [];
      }
    } catch (e) {
      if (!current) return;
      if (e instanceof ApiError && e.status === 401) {
        shop.clearSession();
        router.replace({ name: "login", query: { redirect: route.fullPath } });
      } else error.value = message(e);
    } finally {
      if (current) busy.value = false;
    }
  },
  { immediate: true },
);
</script>
<template>
  <section v-if="home" class="chapter featured-section">
    <ChapterHeading
      index="01"
      label="FEATURED SPOTLIGHT"
      title="精选推荐"
      level="h1"
    />
    <p v-if="shop.announcement" class="notice-bar">
      {{ shop.announcement }}
    </p>
    <div
      v-if="busy"
      class="featured-loading animate-pulse"
      role="status"
      aria-label="正在加载精选推荐"
    ></div>
    <FeaturedCarousel v-else-if="featured.length" :items="featured" />
    <p v-else class="featured-empty">{{ error || "暂无精选商品" }}</p>
  </section>

  <section class="chapter">
    <ChapterHeading
      v-if="home"
      index="02"
      label="DIGITAL CATALOG"
      title="商品目录"
    >
      <RouterLink class="section-hint" to="/products"
        >查看全部 <Icon name="arrow-right"
      /></RouterLink>
    </ChapterHeading>
    <template v-else-if="services">
      <ChapterHeading
        index="03"
        label="CUSTOM SERVICES"
        title="自营技术服务"
        level="h1"
      />
      <p class="section-intro">
        面向个人开发者、独立创作者与轻量团队提供一对一技术定制：涵盖网站搭建、第三方接口与自动化流程，以及可控的
        AI 知识库助手。确认需求范围、交付清单与固定报价后再启动开发。
      </p>
    </template>
    <div v-else class="route-heading">
      <p class="micro">
        {{ favorites ? "SAVED ITEMS" : "DIGITAL & AI CATALOG" }}
      </p>
      <h1>{{ favorites ? "我的收藏" : "全部商品" }}</h1>
    </div>
    <form
      v-if="!services && !favorites"
      class="catalog-filters space-y-4"
      @submit.prevent="filter()"
    >
      <div class="flex flex-wrap gap-2">
        <button
          type="button"
          class="pill"
          :aria-pressed="!category"
          @click="choose('')"
        >
          全部
        </button>
        <button
          v-for="c in groups"
          :key="c.id"
          type="button"
          class="pill"
          :aria-pressed="category === c.slug"
          @click="choose(c.slug)"
        >
          {{ categoryLabel(c, shop.simulatedOrders) }}
        </button>
      </div>
      <div class="filter-controls">
        <div class="field search-field">
          <button aria-label="搜索"><Icon name="search" /></button>
          <input
            v-model="q"
            maxlength="120"
            placeholder="搜索商品名称或品牌（如 ChatGPT、Claude、网站定制）"
            aria-label="搜索商品"
          />
          <button
            v-if="q"
            type="button"
            aria-label="清空搜索"
            @click="
              q = '';
              filter();
            "
          >
            <Icon name="close" />
          </button>
        </div>
        <label v-if="shop.simulatedOrders" class="field"
          ><select
            v-model="delivery"
            class="appearance-none text-xs"
            aria-label="交付方式"
            @change="filter()"
          >
            <option value="">全部交付方式</option>
            <option v-for="(label, key) in deliveries" :key="key" :value="key">
              {{ label }}
            </option></select
          ><Icon name="down"
        /></label>
        <label class="field"
          ><select
            v-model="sort"
            class="appearance-none text-xs"
            aria-label="排序"
            @change="filter()"
          >
            <option value="latest">最新上架</option>
            <option value="price_asc">价格从低到高</option>
            <option value="price_desc">价格从高到低</option></select
          ><Icon name="down"
        /></label>
      </div>
      <div v-if="filtered" class="flex items-center gap-3 text-xs text-muted">
        <span v-if="result && !busy">共 {{ result.total }} 项</span
        ><RouterLink class="btn-ghost" :to="route.path"
          ><Icon name="reset" />重置</RouterLink
        >
      </div>
    </form>
    <div
      v-if="busy"
      class="social-grid animate-pulse"
      role="status"
      aria-label="加载中"
    >
      <div v-for="i in 4" :key="i" class="panel space-y-4">
        <div class="size-14 rounded-xl bg-line"></div>
        <div class="h-5 w-2/3 rounded bg-line"></div>
        <div class="h-14 rounded bg-line"></div>
      </div>
    </div>
    <p v-else-if="error" class="alert" role="alert">
      {{ error }} <button class="underline" @click="router.go(0)">重试</button>
    </p>
    <template v-else-if="result">
      <Cards v-if="result.items.length" :items="result.items" />
      <div v-else class="panel empty">
        <Icon :name="favorites ? 'heart' : 'search'" />{{
          favorites
            ? "还没有收藏的商品"
            : services
              ? "暂无定制服务"
              : "没有匹配的商品"
        }}<RouterLink class="btn-secondary" to="/products"
          >查看全部商品</RouterLink
        >
      </div>
      <div
        v-if="!home && (page > 1 || result.total > result.size)"
        class="flex items-center justify-center gap-5 pt-6"
      >
        <button
          class="btn-secondary round"
          aria-label="上一页"
          :disabled="page <= 1"
          @click="filter(page - 1)"
        >
          <Icon name="arrow-left" />
        </button>
        <span class="font-mono"
          >{{ page }} /
          {{ Math.max(1, Math.ceil(result.total / result.size)) }}</span
        >
        <button
          class="btn-secondary round"
          aria-label="下一页"
          :disabled="page * result.size >= result.total"
          @click="filter(page + 1)"
        >
          <Icon name="arrow-right" />
        </button>
      </div>
    </template>
  </section>

  <section v-if="home && !busy && servicePicks.length" class="chapter">
    <ChapterHeading index="03" label="CUSTOM SERVICES" title="自营技术服务">
      <RouterLink class="section-hint" to="/services"
        >查看合作流程 <Icon name="arrow-right"
      /></RouterLink>
    </ChapterHeading>
    <Cards :items="servicePicks" />
  </section>

  <template v-if="services">
    <section class="chapter">
      <ChapterHeading index="04" label="PROJECT WORKFLOW" title="合作流程" />
      <ol class="social-grid workflow-grid">
        <li
          v-for="(step, index) in steps"
          :key="step.title"
          class="social-card"
        >
          <div class="social-top card-number">
            0{{ index + 1
            }}<Icon
              :name="index === steps.length - 1 ? 'check' : 'arrow-right'"
            />
          </div>
          <div class="social-body">
            <h3>{{ step.title }}</h3>
            <p>{{ step.note }}</p>
          </div>
        </li>
      </ol>
      <p class="mt-4 flex flex-wrap items-center gap-x-4 gap-y-2 text-xs text-muted">
        <span>合作前可提前查阅：</span>
        <RouterLink
          class="underline hover:text-ink"
          :to="{ name: 'policy', params: { document: 'terms' } }"
          >用户协议</RouterLink
        >
        <RouterLink
          class="underline hover:text-ink"
          :to="{ name: 'policy', params: { document: 'privacy' } }"
          >隐私说明</RouterLink
        >
        <RouterLink
          class="underline hover:text-ink"
          :to="{ name: 'policy', params: { document: 'after-sales' } }"
          >售后说明</RouterLink
        >
      </p>
    </section>
    <section class="chapter">
      <ChapterHeading index="05" label="SERVICE REQUEST" title="提交需求与进度查询" />
      <ServiceRequestBox />
    </section>
    <section class="chapter">
      <ChapterHeading index="06" label="CONTACT" title="联系我" />
      <ServiceContacts />
    </section>
  </template>
</template>

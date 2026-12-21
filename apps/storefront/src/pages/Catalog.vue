<script setup lang="ts">
import { ref, watch, computed } from "vue";
import { useRoute, useRouter } from "vue-router";
import {
  api,
  read,
  products,
  shelves as fetchShelves,
  message,
  type CatalogSort,
  type FulfillmentTag,
  type Query,
  type Models,
  type Product,
  type ShelvesResponse,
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
  rawShelves = ref<ShelvesResponse>(),
  rawServicePicks = ref<Product[]>([]),
  rawFeatured = ref<Product[]>([]);
const expandedShelves = ref(new Set<string>());
const categoryCounts = ref(new Map<string, number>());

const catalogView = computed(() => {
  const visible = (p: Product) => visibleProduct(p, shop.simulatedOrders);
  const byId = new Map<number, Product>();
  function shared(p: Product) {
    if (!byId.has(p.id)) byId.set(p.id, p);
    return byId.get(p.id)!;
  }

  const shelvesList = (rawShelves.value?.shelves || [])
    .filter((shelf) => !home || shelf.category.slug !== "services")
    .map((shelf) => {
      const items = shelf.items.filter(visible).map(shared);
      return { ...shelf, items };
    })
    .filter((shelf) => shelf.items.length > 0);

  const items = rawResult.value ? rawResult.value.items.filter(visible).map(shared) : [];
  return {
    result: rawResult.value ? { ...rawResult.value, items } : undefined,
    shelves: shelvesList,
    totalProducts: rawShelves.value?.totalProducts ?? 0,
    totalCards: rawShelves.value?.totalCards ?? 0,
    featured: rawFeatured.value.filter(visible).map(shared),
    servicePicks: rawServicePicks.value.filter(visible).map(shared),
  };
});

const result = computed(() => catalogView.value.result);
const shelfList = computed(() => catalogView.value.shelves);
const featured = computed(() => catalogView.value.featured);
const servicePicks = computed(() => catalogView.value.servicePicks);

const groups = computed(() =>
  [...shop.groups]
    .filter((c) => {
      if (categoryCounts.value.size > 0) return (categoryCounts.value.get(c.slug) || 0) > 0;
      return !["ai-goods", "recharge", "tools"].includes(c.slug);
    })
    .sort((a, b) => (a.sortOrder ?? 100) - (b.sortOrder ?? 100) || a.id - b.id),
);

const busy = ref(true),
  error = ref("");
const q = ref(""),
  category = ref(""),
  delivery = ref<Query["delivery"] | "">(""),
  fulfillment = ref<FulfillmentTag | "">(""),
  grouped = ref(true),
  sort = ref<CatalogSort>("priority");

const page = computed(() =>
  Math.max(1, Math.floor(Number(route.query.page) || 1)),
);

const showShelves = computed(
  () =>
    !services &&
    !favorites &&
    !category.value &&
    !String(route.query.q || "").trim() &&
    !delivery.value &&
    sort.value === "priority",
);

const fulfillmentOptions: { key: FulfillmentTag | ""; label: string }[] = [
  { key: "", label: "全部形态" },
  { key: "RECHARGE", label: "官方直充" },
  { key: "ACCOUNT", label: "成品账号" },
  { key: "CODE_VERIFY", label: "卡密接码" },
];

function filter(next = 1) {
  router.push({
    path: home ? "/products" : route.path,
    query: {
      q: q.value.trim() || undefined,
      category: category.value || undefined,
      delivery: delivery.value || undefined,
      fulfillment: fulfillment.value || undefined,
      grouped: grouped.value ? undefined : "false",
      sort: sort.value === "priority" ? undefined : sort.value,
      page: next === 1 ? undefined : next,
    },
  });
}

const filtered = computed(() =>
  Boolean(
    category.value ||
    delivery.value ||
    fulfillment.value ||
    route.query.q ||
    sort.value !== "priority" ||
    !grouped.value,
  ),
);

const steps = serviceWorkflowSteps;

function choose(slug: string) {
  category.value = slug;
  filter();
}

function chooseFulfillment(tag: FulfillmentTag | "") {
  fulfillment.value = tag;
  filter();
}

function toggleGrouped(next: boolean) {
  if (grouped.value === next) return;
  grouped.value = next;
  filter();
}

function shelfItems(slug: string, items: Product[]) {
  if (home) return items.slice(0, 4);
  if (expandedShelves.value.has(slug) || items.length <= 8) return items;
  return items.slice(0, 8);
}

function toggleShelfExpand(slug: string) {
  const next = new Set(expandedShelves.value);
  if (next.has(slug)) next.delete(slug);
  else next.add(slug);
  expandedShelves.value = next;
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
    fulfillment.value = String(route.query.fulfillment || "") as FulfillmentTag | "";
    grouped.value = route.query.grouped !== "false";
    sort.value = (route.query.sort || "priority") as CatalogSort;
    busy.value = true;
    error.value = "";
    const paging = { page: page.value, size: grouped.value ? 24 : 20 };
    const useShelvesMode =
      !services &&
      !favorites &&
      !category.value &&
      !q.value.trim() &&
      !delivery.value &&
      sort.value === "priority";

    try {
      const [shelvesData, pageData, picks, custom] = await Promise.all([
        useShelvesMode || (!services && !favorites && categoryCounts.value.size === 0)
          ? fetchShelves({
              fulfillment: fulfillment.value || undefined,
              grouped: grouped.value,
            })
          : undefined,
        useShelvesMode
          ? undefined
          : favorites
            ? read(api.GET("/api/v1/favorites", { params: { query: paging } }))
            : products({
                ...paging,
                services,
                q: q.value,
                category: category.value,
                sort: sort.value,
                delivery: delivery.value || undefined,
                fulfillment: fulfillment.value || undefined,
                grouped: grouped.value,
              }),
        home ? products({ featured: true, size: 6 }) : undefined,
        home ? products({ services: true, size: 3 }) : undefined,
      ]);
      if (current) {
        if (shelvesData) {
          rawShelves.value = shelvesData;
          if (!fulfillment.value) {
            const counts = new Map<string, number>();
            for (const s of shelvesData.shelves) {
              counts.set(s.category.slug, s.totalProducts);
            }
            categoryCounts.value = counts;
          }
        }
        rawResult.value = pageData;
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
      title="商品货架"
    >
      <RouterLink class="section-hint" to="/products"
        >查看全部
        <span v-if="catalogView.totalProducts">({{ catalogView.totalProducts }})</span>
        <Icon name="arrow-right"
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
      class="catalog-filters space-y-3"
      @submit.prevent="filter()"
    >
      <!-- 第一行：6 大一级品牌/场景分类胶囊 -->
      <div class="flex flex-wrap gap-2">
        <button
          type="button"
          class="pill"
          :aria-pressed="!category"
          @click="choose('')"
        >
          全部货架
          <span v-if="catalogView.totalProducts" class="pill-count">{{
            catalogView.totalProducts
          }}</span>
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
          <span v-if="categoryCounts.get(c.slug)" class="pill-count">{{
            categoryCounts.get(c.slug)
          }}</span>
        </button>
      </div>

      <!-- 第二行：二级交付形态轻胶囊 + 搜索 + 排序 + 聚合/平铺开关 -->
      <div class="filter-bar-secondary">
        <div class="fulfillment-pills" role="group" aria-label="交付形态筛选">
          <button
            v-for="opt in fulfillmentOptions"
            :key="opt.key"
            type="button"
            class="mini-pill"
            :aria-pressed="fulfillment === opt.key"
            @click="chooseFulfillment(opt.key)"
          >
            {{ opt.label }}
          </button>
        </div>

        <div class="filter-right-controls">
          <div class="field search-field">
            <button aria-label="搜索"><Icon name="search" /></button>
            <input
              v-model="q"
              maxlength="120"
              placeholder="搜索商品、品牌或系列"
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
              <option value="">全部交付</option>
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
              <option value="priority">推荐排序</option>
              <option value="latest">最新上架</option>
              <option value="price_asc">价格从低到高</option>
              <option value="price_desc">价格从高到低</option></select
            ><Icon name="down"
          /></label>
          <div class="view-mode-toggle" role="group" aria-label="展示模式">
            <button
              type="button"
              :aria-pressed="grouped"
              @click="toggleGrouped(true)"
            >
              系列聚合
            </button>
            <button
              type="button"
              :aria-pressed="!grouped"
              @click="toggleGrouped(false)"
            >
              全部平铺
            </button>
          </div>
        </div>
      </div>

      <div v-if="filtered" class="flex items-center gap-3 text-xs text-muted">
        <span v-if="showShelves && !busy">
          共 {{ catalogView.totalProducts }} 款 · 展示 {{ catalogView.totalCards }} 张卡片
        </span>
        <span v-else-if="result && !busy">共 {{ result.total }} 项</span>
        <RouterLink class="btn-ghost" :to="route.path"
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

    <!-- 形态 1：分组货架展陈（Sectioned Shelves） -->
    <template v-else-if="showShelves">
      <div v-if="shelfList.length" class="shelves-stack">
        <section
          v-for="(shelf, idx) in shelfList"
          :key="shelf.category.id"
          class="shelf-block"
        >
          <header class="shelf-head">
            <div class="shelf-head-left">
              <span class="shelf-index"
                >02.{{ idx + 1 }} · {{ shelf.category.slug.toUpperCase() }}</span
              >
              <div class="shelf-title-row">
                <h3>{{ categoryLabel(shelf.category, shop.simulatedOrders) }}</h3>
                <span class="shelf-meta">共 {{ shelf.totalProducts }} 款</span>
              </div>
            </div>
            <RouterLink
              class="section-hint"
              :to="{
                path: '/products',
                query: {
                  category: shelf.category.slug,
                  fulfillment: fulfillment || undefined,
                  grouped: grouped ? undefined : 'false',
                },
              }"
            >
              查看本分类全部 <Icon name="arrow-right" />
            </RouterLink>
          </header>
          <Cards :items="shelfItems(shelf.category.slug, shelf.items)" />
          <div
            v-if="!home && shelf.items.length > 8"
            class="shelf-expand-row"
          >
            <button
              type="button"
              class="btn-secondary"
              @click="toggleShelfExpand(shelf.category.slug)"
            >
              {{
                expandedShelves.has(shelf.category.slug)
                  ? "收起部分卡片"
                  : `展开剩余 ${shelf.items.length - 8} 张卡片`
              }}
            </button>
          </div>
        </section>
      </div>
      <div v-else class="panel empty">
        <Icon name="search" />当前筛选下暂无商品
        <RouterLink class="btn-secondary" to="/products">查看全部商品</RouterLink>
      </div>
    </template>

    <!-- 单分类 / 搜索 / 排序 / 收藏 视图 -->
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
        >查看合作流程 &amp; 提交需求单 <Icon name="arrow-right"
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
      <ChapterHeading index="05" label="SERVICE REQUEST" title="发起定制需求">
        <RouterLink class="section-hint" :to="{ path: '/support', query: { tab: 'progress' } }">
          已有单号？查询定制进度 <Icon name="arrow-right" />
        </RouterLink>
      </ChapterHeading>
      <ServiceRequestBox />
    </section>
    <section class="chapter">
      <ChapterHeading index="06" label="CONTACT" title="联系我" />
      <ServiceContacts />
    </section>
  </template>
</template>

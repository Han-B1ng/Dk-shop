<script setup lang="ts">
import type { Product } from "@shop/api-client";
import {
  productTitle,
  productSummary,
  price,
  syncTime,
  useFavorite,
  useShop,
} from "../shop";
import ProductStage from "./ProductStage.vue";
import StatusBadge from "./StatusBadge.vue";
import Icon from "./Icon.vue";
defineProps<{ p: Product; priority?: boolean }>();
const shop = useShop();
const toggle = useFavorite();
</script>
<template>
  <article class="featured-slide">
    <RouterLink
      :to="'/products/' + p.slug"
      :aria-label="productTitle(p, shop.simulatedOrders)"
    >
      <ProductStage :product="p" :src="p.coverImage" :priority="priority" />
    </RouterLink>
    <div class="min-w-0 space-y-4 lg:py-3">
      <div class="flex items-center gap-3">
        <StatusBadge :product="p" />
      </div>
      <h3 class="text-2xl font-semibold tracking-tight lg:text-3xl">
        {{ productTitle(p, shop.simulatedOrders) }}
      </h3>
      <p class="line-clamp-3 leading-6 text-muted">
        {{ productSummary(p, shop.simulatedOrders) }}
      </p>
      <div
        v-if="
          p.attributes?.length &&
          (shop.simulatedOrders || p.sourceType === 'SELF')
        "
        class="flex flex-wrap gap-2"
      >
        <span
          v-for="a in p.attributes"
          :key="a.label"
          class="rounded-full border border-line bg-line px-3 py-1 text-xs"
          :title="a.label"
          >{{ a.value }}</span
        >
      </div>
      <div class="space-y-1 border-t border-line pt-4">
        <p class="price text-3xl">
          {{ price(p, undefined, shop.simulatedOrders) }}
        </p>
        <time v-if="p.priceSyncedAt" class="micro" :datetime="p.priceSyncedAt"
          >公开参考价 · 同步于 {{ syncTime(p.priceSyncedAt) }}</time
        >
      </div>
      <div class="flex items-center gap-3">
        <RouterLink class="btn-primary" :to="'/products/' + p.slug"
          >{{ shop.simulatedOrders ? "查看详情" : "查看咨询详情" }}
          <Icon name="arrow-right"
        /></RouterLink>
        <button
          class="btn-secondary round"
          :aria-label="
            (p.favorite ? '取消收藏' : '收藏') +
            productTitle(p, shop.simulatedOrders)
          "
          :aria-pressed="p.favorite"
          :disabled="shop.saving.has(p.slug)"
          @click="toggle(p)"
        >
          <Icon :name="p.favorite ? 'heart-filled' : 'heart'" />
        </button>
      </div>
    </div>
  </article>
</template>

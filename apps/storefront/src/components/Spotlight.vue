<script setup lang="ts">
import type { Product } from "@shop/api-client";
import { price, syncTime, useFavorite, useShop } from "../shop";
import ProductStage from "./ProductStage.vue";
import StatusBadge from "./StatusBadge.vue";
import Icon from "./Icon.vue";
defineProps<{ p: Product }>();
const shop = useShop();
const toggle = useFavorite();
</script>
<template>
  <article class="featured-slide">
    <RouterLink :to="'/products/' + p.slug" :aria-label="p.title">
      <ProductStage :product="p" :src="p.coverImage" />
    </RouterLink>
    <div class="min-w-0 space-y-4 lg:py-3">
      <div class="flex items-center gap-3">
        <StatusBadge :product="p" />
      </div>
      <h3 class="text-2xl font-semibold tracking-tight lg:text-3xl">
        {{ p.title }}
      </h3>
      <p class="line-clamp-3 leading-6 text-muted">{{ p.summary }}</p>
      <div v-if="p.attributes?.length" class="flex flex-wrap gap-2">
        <span
          v-for="a in p.attributes"
          :key="a.label"
          class="rounded-full border border-line bg-line px-3 py-1 text-xs"
          :title="a.label"
          >{{ a.value }}</span
        >
      </div>
      <div class="space-y-1 border-t border-line pt-4">
        <p class="price text-3xl">{{ price(p) }}</p>
        <time v-if="p.priceSyncedAt" class="micro" :datetime="p.priceSyncedAt"
          >公开参考价 · 同步于 {{ syncTime(p.priceSyncedAt) }}</time
        >
      </div>
      <div class="flex items-center gap-3">
        <RouterLink class="btn-primary" :to="'/products/' + p.slug"
          >{{
            p.formFields?.some((f) => f.key === "account")
              ? "立即前往充值"
              : "查看详情"
          }}
          <Icon name="arrow-right"
        /></RouterLink>
        <button
          class="btn-secondary round"
          :aria-label="(p.favorite ? '取消收藏' : '收藏') + p.title"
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

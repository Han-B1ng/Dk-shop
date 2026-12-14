<script setup lang="ts">
import type { Product } from "@shop/api-client";
import { price, deliveries } from "../shop";
defineProps<{ items: Product[] }>();
</script>
<template>
  <div class="grid-list">
    <RouterLink
      v-for="p in items"
      :key="p.id"
      :to="'/products/' + p.slug"
      class="panel flex flex-col gap-3 transition hover:-translate-y-1 hover:text-ink"
    >
      <img v-if="p.coverImage" class="h-36 rounded-xl object-cover" :src="p.coverImage" alt="" />
      <span v-else class="mark font-mono text-4xl">{{ p.iconText || "H" }}</span>
      <span class="text-xs text-muted">{{
        p.pricingType === "CUSTOM" ? "定制服务" : p.purchasable ? deliveries[p.deliveryType] : "暂未开放"
      }}</span>
      <h2>{{ p.title }}</h2>
      <p class="grow text-sm text-muted">{{ p.summary }}</p>
      <div class="flex justify-between font-mono">
        <span>{{ price(p) }}</span
        ><span>{{ p.favorite ? "♥" : "↗" }}</span>
      </div>
    </RouterLink>
  </div>
</template>

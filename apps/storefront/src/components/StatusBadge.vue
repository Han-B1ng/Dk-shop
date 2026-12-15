<script setup lang="ts">
import { computed } from "vue";
import type { Product } from "@shop/api-client";
import { statusBadge, useShop } from "../shop";
const props = defineProps<{ product: Product; simulated?: boolean }>();
const shop = useShop();
const badge = computed(() =>
  props.simulated
    ? { text: "可模拟购买", color: "var(--status-instant)" }
    : !shop.simulatedOrders
      ? {
          text:
            props.product.pricingType === "CUSTOM" ? "定制咨询" : "私信咨询",
          color: "var(--status-custom)",
        }
      : statusBadge(props.product),
);
</script>
<template>
  <span
    class="status-badge inline-flex items-center gap-2 rounded-full border border-line bg-panel px-3 py-1.5 text-xs"
  >
    <i class="size-1.5 rounded-full" :style="{ background: badge.color }"></i
    >{{ badge.text }}
  </span>
</template>
<style scoped>
i {
  box-shadow: 0 0 0 3px
    color-mix(in srgb, v-bind("badge.color") 14%, var(--line));
}
</style>

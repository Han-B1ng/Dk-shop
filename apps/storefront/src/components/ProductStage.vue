<script setup lang="ts">
import { ref } from "vue";
import type { Product } from "@shop/api-client";
import { deliveries, productTitle, useShop } from "../shop";
import Monogram from "./Monogram.vue";
defineProps<{ product: Product; src?: string | null; priority?: boolean }>();
const shop = useShop();
const emit = defineEmits<{ failed: [src: string] }>();
const failed = ref("");
function reject(src: string) {
  failed.value = src;
  emit("failed", src);
}
</script>
<template>
  <img
    v-if="src && failed !== src"
    :key="src"
    :src="src"
    referrerpolicy="no-referrer"
    :loading="priority ? 'eager' : 'lazy'"
    :fetchpriority="priority ? 'high' : undefined"
    decoding="async"
    @error="reject(src)"
    :alt="productTitle(product, shop.simulatedOrders)"
    class="aspect-[16/10] w-full rounded-[10px] border border-line bg-panel object-contain"
  />
  <div
    v-else
    class="stage panel relative grid aspect-[16/10] place-items-center overflow-hidden"
  >
    <span
      v-if="product.iconText && product.iconText !== 'H'"
      class="mark text-center text-[clamp(48px,8vw,112px)] leading-none"
      >{{ product.iconText }}</span
    >
    <Monogram v-else class="absolute h-4/5" />
    <span class="micro absolute bottom-4 left-5"
      >{{ product.sourceType === "SELF" ? "自营" : "供应商" }} /
      {{
        shop.simulatedOrders ? deliveries[product.deliveryType] : "私信咨询"
      }}</span
    >
  </div>
</template>
<style scoped>
.stage {
  background: var(--brushed), var(--material);
}
</style>

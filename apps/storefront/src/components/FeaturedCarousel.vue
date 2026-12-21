<script setup lang="ts">
import { ref } from "vue";
import type { Product } from "@shop/api-client";
import { productTitle, useShop } from "../shop";
import Icon from "./Icon.vue";
import Spotlight from "./Spotlight.vue";

const props = defineProps<{ items: Product[] }>();
const shop = useShop();
const track = ref<HTMLElement>();
const current = ref(0);

function syncCurrent() {
  if (!track.value?.clientWidth) return;
  const index = Math.round(track.value.scrollLeft / track.value.clientWidth);
  current.value = Math.max(0, Math.min(index, props.items.length - 1));
}

function goTo(index: number) {
  if (!track.value || props.items.length < 2) return;
  const next = (index + props.items.length) % props.items.length;
  track.value.scrollTo({
    left: next * track.value.clientWidth,
    behavior: matchMedia("(prefers-reduced-motion: reduce)").matches
      ? "instant"
      : "smooth",
  });
}
</script>

<template>
  <div class="featured-carousel" aria-label="精选商品轮播" role="group">
    <div
      ref="track"
      class="featured-track"
      @scroll.passive="syncCurrent"
      @keydown.left.prevent="goTo(current - 1)"
      @keydown.right.prevent="goTo(current + 1)"
    >
      <Spotlight
        v-for="(product, index) in items"
        :key="product.id"
        :p="product"
        :priority="index === 0"
        :inert="index !== current"
      />
    </div>
    <div v-if="items.length > 1" class="featured-controls">
      <button
        type="button"
        class="icon-button"
        aria-label="上一张精选商品"
        @click="goTo(current - 1)"
      >
        <Icon name="arrow-left" />
      </button>
      <div class="featured-dots">
        <button
          v-for="(product, index) in items"
          :key="product.id"
          type="button"
          :aria-label="'切换到 ' + productTitle(product, shop.simulatedOrders)"
          :aria-current="index === current ? 'true' : undefined"
          @click="goTo(index)"
        ></button>
      </div>
      <span class="card-number tabular-nums" aria-live="polite"
        >{{ String(current + 1).padStart(2, "0") }} /
        {{ String(items.length).padStart(2, "0") }}</span
      >
      <button
        type="button"
        class="icon-button"
        aria-label="下一张精选商品"
        @click="goTo(current + 1)"
      >
        <Icon name="arrow-right" />
      </button>
    </div>
  </div>
</template>

<script setup lang="ts">
import { ref } from "vue";
import type { Product } from "@shop/api-client";
import {
  productTitle,
  productSummary,
  price,
  seriesPrice,
  isSeriesCard,
  fulfillmentLabel,
  useShop,
  useFavorite,
} from "../shop";
import { moveSpotlight } from "../composables/useSpotlight";
import Icon from "./Icon.vue";
import StatusBadge from "./StatusBadge.vue";

defineProps<{ items: Product[] }>();
const broken = ref(new Set<string>());
const shop = useShop();
const toggle = useFavorite();

function cover(product: Product) {
  return product.coverImage && !broken.value.has(product.coverImage)
    ? product.coverImage
    : undefined;
}

function cardTitle(p: Product) {
  if (isSeriesCard(p) && p.groupTitle) return p.groupTitle;
  return productTitle(p, shop.simulatedOrders);
}

function previewVariants(p: Product) {
  return (p.seriesVariants || []).slice(0, 3);
}

function extraVariantCount(p: Product) {
  const total = p.seriesCount ?? p.seriesVariants?.length ?? 1;
  return Math.max(0, total - 3);
}
</script>

<template>
  <div class="social-grid">
    <article
      v-for="(p, index) in items"
      :key="p.id"
      class="social-card product-card"
      :class="{ 'series-card': isSeriesCard(p) }"
      @pointermove="moveSpotlight"
    >
      <RouterLink :to="'/products/' + p.slug" class="product-card-body">
        <div class="social-top">
          <span
            v-if="!cover(p)"
            class="product-card-mark mark"
            aria-hidden="true"
            >{{ p.iconText || "H" }}</span
          >
          <span class="card-number" aria-hidden="true">{{
            String(index + 1).padStart(2, "0")
          }}</span>
          <span v-if="isSeriesCard(p)" class="series-badge">
            {{ p.seriesCount }} 款可选
          </span>
          <StatusBadge v-else :product="p" />
          <span v-if="p.featured" class="card-featured">精选</span>
        </div>
        <img
          v-if="cover(p)"
          class="product-card-cover"
          :src="cover(p)"
          referrerpolicy="no-referrer"
          loading="lazy"
          decoding="async"
          alt=""
          @error="broken.add(p.coverImage!)"
        />
        <div class="social-body">
          <h3>{{ cardTitle(p) }}</h3>
          <div v-if="isSeriesCard(p) && previewVariants(p).length" class="variant-previews">
            <span
              v-for="v in previewVariants(p)"
              :key="v.slug"
              class="variant-chip"
            >
              {{ v.variantLabel || v.title }}
            </span>
            <span v-if="extraVariantCount(p) > 0" class="variant-chip more">
              +{{ extraVariantCount(p) }}
            </span>
          </div>
          <p v-else class="line-clamp-2">
            {{ productSummary(p, shop.simulatedOrders) }}
          </p>
        </div>
        <p
          v-if="!isSeriesCard(p) && fulfillmentLabel(p.fulfillmentTag) && p.fulfillmentTag !== 'CUSTOM'"
          class="delivery-note"
        >
          <span>{{ fulfillmentLabel(p.fulfillmentTag) }}</span>
          <template v-if="shop.simulatedOrders && p.deliveryNote">
            · {{ p.deliveryNote }}
          </template>
        </p>
        <p v-else-if="shop.simulatedOrders && p.deliveryNote" class="delivery-note">
          <Icon name="clock" /><span>{{ p.deliveryNote }}</span>
        </p>
        <div class="social-bottom">
          <span class="price">{{
            isSeriesCard(p)
              ? seriesPrice(p, shop.simulatedOrders)
              : price(p, undefined, shop.simulatedOrders)
          }}</span>
          <span class="card-link"><Icon name="arrow-up-right" /></span>
        </div>
      </RouterLink>
      <button
        type="button"
        class="card-favorite icon-button"
        :aria-label="
          (p.favorite ? '取消收藏' : '收藏') + cardTitle(p)
        "
        :aria-pressed="p.favorite"
        :disabled="shop.saving.has(p.slug)"
        @click="toggle(p)"
      >
        <Icon :name="p.favorite ? 'heart-filled' : 'heart'" />
      </button>
    </article>
  </div>
</template>

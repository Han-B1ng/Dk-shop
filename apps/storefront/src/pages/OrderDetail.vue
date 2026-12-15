<script setup lang="ts">
import { computed } from "vue";
import { orders, type Product } from "@shop/api-client";
import { useOrder, useOrderClock } from "../composables/useOrder";
import {
  canPay,
  deliveryStatuses,
  orderStatus,
  orderStatuses,
  testNotice,
  yuan,
} from "../order-flow";
import { deliveries, syncTime, useShop } from "../shop";
import Icon from "../components/Icon.vue";

const shop = useShop();
const { order, orderNo, loading, error, load } = useOrder();
const now = useOrderClock();
const status = computed(
  () => order.value && orderStatus(order.value, now.value),
);
const fulfilled = computed(
  () =>
    order.value?.status === "COMPLETED" &&
    order.value.paymentStatus === "PAID" &&
    order.value.deliveryStatus === "DELIVERED",
);
const deliveryLabel = computed(() => {
  if (!order.value) return "";
  const type = order.value.deliveryType;
  return deliveries[type as Product["deliveryType"]] ?? type;
});
const timeline = computed(() =>
  [...(order.value?.events ?? [])].sort(
    (a, b) => Date.parse(a.at) - Date.parse(b.at),
  ),
);
const support = computed(() => {
  if (!shop.site?.telegram) return "";
  const url = new URL(shop.site.telegram);
  url.searchParams.set(
    "text",
    `你好，我想咨询模拟订单 ${orderNo} 的售后问题。`,
  );
  return url.href;
});
</script>

<template>
  <nav class="breadcrumb" aria-label="面包屑导航">
    <RouterLink
      class="inline-flex items-center gap-2 hover:text-ink"
      to="/orders"
    >
      <Icon name="arrow-left" />我的订单
    </RouterLink>
    / <span class="truncate text-ink">订单详情</span>
  </nav>
  <p v-if="loading" class="panel empty" role="status">正在读取订单…</p>
  <div v-else-if="error" class="panel empty">
    <p role="alert">{{ error }}</p>
    <button class="btn-secondary" @click="load">重新加载</button>
  </div>
  <section v-else-if="order && status" class="mx-auto max-w-4xl space-y-5">
    <header class="space-y-3">
      <h1>订单详情</h1>
      <p class="notice-bar flex items-start gap-2">
        <Icon name="shield" />{{ testNotice }}
      </p>
    </header>
    <section class="panel space-y-5">
      <div class="flex flex-wrap items-start justify-between gap-3">
        <div class="min-w-0">
          <h2>{{ order.title }}</h2>
          <p class="mt-1 text-muted">
            {{ order.skuName }} · {{ deliveryLabel }} · 1 件
          </p>
          <p class="mt-2 font-mono text-xs text-muted">{{ order.orderNo }}</p>
        </div>
        <strong class="price text-2xl">{{ yuan(order.amount) }}</strong>
      </div>
      <dl class="grid gap-4 border-t border-line pt-4 sm:grid-cols-2">
        <div>
          <dt class="text-xs text-muted">订单状态</dt>
          <dd class="mt-1">{{ orderStatuses[status] ?? status }}</dd>
        </div>
        <div>
          <dt class="text-xs text-muted">模拟支付</dt>
          <dd class="mt-1">
            {{ order.paymentStatus === "PAID" ? "已支付" : "未支付" }}
          </dd>
        </div>
        <div>
          <dt class="text-xs text-muted">下单时间</dt>
          <dd class="mt-1">{{ syncTime(order.createdAt) }}</dd>
        </div>
        <div>
          <dt class="text-xs text-muted">测试联系方式</dt>
          <dd class="mt-1">{{ order.contact }}</dd>
        </div>
      </dl>
      <div class="flex flex-wrap gap-2">
        <RouterLink
          v-if="canPay(order, now)"
          class="btn-primary"
          :to="{ name: 'pay', params: { orderNo } }"
          >继续支付</RouterLink
        >
        <RouterLink
          class="btn-secondary"
          :to="{ name: 'detail', params: { slug: order.slug } }"
          >查看商品</RouterLink
        >
      </div>
    </section>
    <div class="grid items-start gap-5 md:grid-cols-2">
      <section class="panel space-y-4">
        <h2>订单时间线</h2>
        <ol
          v-if="timeline.length"
          class="space-y-4 border-l border-line-strong pl-4"
        >
          <li
            v-for="(event, index) in timeline"
            :key="index"
            class="relative before:absolute before:top-1.5 before:-left-[20px] before:size-2 before:rounded-full before:bg-muted"
          >
            <time class="font-mono text-xs text-muted" :datetime="event.at">{{
              syncTime(event.at)
            }}</time>
            <p class="mt-1 whitespace-pre-wrap">{{ event.message }}</p>
          </li>
        </ol>
        <p v-else class="text-muted">暂无进度记录。</p>
      </section>
      <section class="panel space-y-4">
        <h2>模拟交付</h2>
        <p>
          {{ deliveryStatuses[order.deliveryStatus] ?? order.deliveryStatus }}
        </p>
        <div
          v-if="fulfilled && order.content"
          class="space-y-2 rounded-lg border border-line bg-base p-3"
        >
          <p class="whitespace-pre-wrap font-mono text-sm">
            {{ order.content }}
          </p>
          <button
            class="btn-secondary"
            @click="shop.copy(order.content, '交付内容')"
          >
            <Icon name="copy" />复制交付内容
          </button>
        </div>
        <a
          v-if="fulfilled && order.deliveryType === 'DOWNLOAD'"
          class="btn-primary"
          :href="orders.downloadUrl(orderNo)"
          download
          >下载交付内容</a
        >
        <div class="border-t border-line pt-4">
          <a
            v-if="support"
            class="btn-secondary"
            :href="support"
            target="_blank"
            rel="noopener"
          >
            联系售后<Icon name="arrow-up-right" />
          </a>
          <RouterLink v-else class="btn-secondary" to="/services"
            >查看售后联系方式</RouterLink
          >
        </div>
      </section>
    </div>
  </section>
</template>

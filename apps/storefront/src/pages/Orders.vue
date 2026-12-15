<script setup lang="ts">
import { computed, onMounted, ref } from "vue";
import { message, orders, type Order } from "@shop/api-client";
import { useOrderClock } from "../composables/useOrder";
import {
  canPay,
  orderStatus,
  orderStatuses,
  testNotice,
  yuan,
} from "../order-flow";
import { syncTime, useShop } from "../shop";
import Icon from "../components/Icon.vue";

const shop = useShop();
const now = useOrderClock();
const items = ref<Order[]>([]);
const filter = ref("");
const loading = ref(true);
const error = ref("");
const cancelError = ref("");
const confirming = ref("");
const cancelling = ref(false);
const filtered = computed(() =>
  items.value.filter(
    (order) => !filter.value || orderStatus(order, now.value) === filter.value,
  ),
);

async function load() {
  loading.value = true;
  error.value = "";
  try {
    items.value = await orders.list();
  } catch (e) {
    error.value = message(e);
  } finally {
    loading.value = false;
  }
}

async function cancel(order: Order) {
  if (cancelling.value || !canPay(order)) return;
  cancelling.value = true;
  cancelError.value = "";
  try {
    const updated = await orders.cancel(order.orderNo);
    items.value = items.value.map((item) =>
      item.orderNo === updated.orderNo ? updated : item,
    );
    confirming.value = "";
    shop.notify(
      updated.status === "CANCELLED" ? "订单已取消" : "订单状态已更新",
    );
  } catch (e) {
    cancelError.value = message(e);
    await load();
  } finally {
    cancelling.value = false;
  }
}

onMounted(load);
</script>

<template>
  <section class="mx-auto max-w-4xl space-y-5">
    <header class="space-y-3">
      <h1>我的订单</h1>
      <p class="notice-bar flex items-start gap-2">
        <Icon name="shield" />{{ testNotice }}
      </p>
    </header>
    <div class="flex flex-wrap items-center justify-between gap-3">
      <label class="flex items-center gap-3">
        <span class="text-muted">订单状态</span>
        <select
          v-model="filter"
          class="field"
          @change="
            confirming = '';
            cancelError = '';
          "
        >
          <option value="">全部状态</option>
          <option
            v-for="(label, status) in orderStatuses"
            :key="status"
            :value="status"
          >
            {{ label }}
          </option>
        </select>
      </label>
      <RouterLink class="btn-ghost" to="/products"
        >浏览商品<Icon name="arrow-right"
      /></RouterLink>
    </div>
    <p v-if="cancelError" class="alert" role="alert">{{ cancelError }}</p>
    <p v-if="loading" class="panel empty" role="status">正在加载订单…</p>
    <div v-else-if="error" class="panel empty">
      <p role="alert">{{ error }}</p>
      <button class="btn-secondary" @click="load">重新加载</button>
    </div>
    <div v-else-if="!filtered.length" class="panel empty">
      <p>{{ filter ? "当前状态下没有订单" : "你还没有测试订单" }}</p>
      <button v-if="filter" class="btn-secondary" @click="filter = ''">
        查看全部订单
      </button>
      <RouterLink v-else class="btn-primary" to="/products"
        >浏览商品</RouterLink
      >
    </div>
    <ul v-else class="space-y-3">
      <li
        v-for="order in filtered"
        :key="order.orderNo"
        class="panel space-y-4"
      >
        <div
          class="flex flex-wrap items-center justify-between gap-2 text-xs text-muted"
        >
          <span class="font-mono">{{ order.orderNo }}</span>
          <span class="rounded-full border border-line px-3 py-1 text-ink">{{
            orderStatuses[orderStatus(order, now)] ?? order.status
          }}</span>
        </div>
        <div class="flex flex-wrap items-start justify-between gap-3">
          <div class="min-w-0">
            <h2 class="text-xl">{{ order.title }}</h2>
            <p class="mt-1 text-muted">{{ order.skuName }} · 1 件</p>
          </div>
          <strong class="price text-xl">{{ yuan(order.amount) }}</strong>
        </div>
        <div
          class="flex flex-wrap items-center justify-between gap-3 border-t border-line pt-4"
        >
          <time class="text-xs text-muted" :datetime="order.createdAt">{{
            syncTime(order.createdAt)
          }}</time>
          <div class="flex w-full flex-wrap gap-2 sm:w-auto">
            <RouterLink
              class="btn-secondary"
              :to="{ name: 'order-detail', params: { orderNo: order.orderNo } }"
              >订单详情</RouterLink
            >
            <template v-if="canPay(order, now)">
              <RouterLink
                class="btn-primary"
                :to="{ name: 'pay', params: { orderNo: order.orderNo } }"
                >继续支付</RouterLink
              >
              <button
                class="btn-ghost"
                :disabled="cancelling"
                :aria-expanded="confirming === order.orderNo"
                @click="
                  confirming = order.orderNo;
                  cancelError = '';
                "
              >
                取消订单
              </button>
            </template>
          </div>
        </div>
        <div
          v-if="confirming === order.orderNo && canPay(order, now)"
          class="space-y-3 rounded-lg border border-line bg-base p-3"
        >
          <p>确认取消此测试订单？</p>
          <div class="flex flex-wrap gap-2">
            <button
              class="btn-secondary"
              :disabled="cancelling"
              @click="cancel(order)"
            >
              {{ cancelling ? "取消中…" : "确认取消" }}
            </button>
            <button
              class="btn-ghost"
              :disabled="cancelling"
              @click="confirming = ''"
            >
              保留订单
            </button>
          </div>
        </div>
      </li>
    </ul>
  </section>
</template>

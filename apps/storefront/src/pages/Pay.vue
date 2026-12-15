<script setup lang="ts">
import { computed, ref } from "vue";
import { useRoute, useRouter } from "vue-router";
import { message, orders } from "@shop/api-client";
import Icon from "../components/Icon.vue";
import { useOrder, useOrderClock } from "../composables/useOrder";
import {
  canPay,
  deliveryStatuses,
  orderStatus,
  orderStatuses,
  testNotice,
  yuan,
} from "../order-flow";

const route = useRoute();
const router = useRouter();
const { order, orderNo, loading, error, load } = useOrder();
const now = useOrderClock();
const result = computed(() => route.name === "pay-result");
const payable = computed(() => !!order.value && canPay(order.value, now.value));
const status = computed(
  () => order.value && orderStatus(order.value, now.value),
);
const countdown = computed(() => {
  if (!order.value || !payable.value) return "00:00";
  const seconds = Math.ceil(
    (Date.parse(order.value.expiresAt) - now.value) / 1000,
  );
  const pad = (value: number) => String(value).padStart(2, "0");
  return pad(Math.floor(seconds / 60)) + ":" + pad(seconds % 60);
});
const params = { orderNo };
const scenarios = [
  { value: "SUCCESS", label: "模拟成功" },
  { value: "FAIL", label: "模拟支付失败" },
  { value: "TIMEOUT", label: "模拟供应商超时" },
] as const;
const scenario = ref<(typeof scenarios)[number]["value"]>("SUCCESS");
const busy = ref(false);
const payError = ref("");
const resultCopy = computed(() => {
  const current = order.value;
  if (!current) return;
  if (current.paymentStatus === "PAID") {
    const delivery = current.deliveryStatus;
    if (delivery === "UNKNOWN" || delivery === "MANUAL_REVIEW") {
      return {
        title: "模拟支付成功，交付待确认",
        text: "模拟交付结果需要核对，请在订单详情查看进度。此订单已支付，无需重试支付。",
      };
    }
    return {
      title: "模拟支付成功",
      text: deliveryStatuses[delivery] ?? delivery,
    };
  }
  if (!payable.value) {
    return {
      title: (status.value && orderStatuses[status.value]) || "订单不可支付",
      text: "请查看订单详情，确认当前订单状态。",
    };
  }
  if (current.payments.some((payment) => payment.status === "FAIL")) {
    return {
      title: "模拟支付失败",
      text: "订单仍待支付。你可以在倒计时结束前重新模拟。",
    };
  }
  return { title: "待模拟支付", text: "请返回支付页选择模拟场景。" };
});

async function submit() {
  const current = order.value;
  if (!current || busy.value || !canPay(current)) return;
  busy.value = true;
  payError.value = "";
  try {
    order.value = await orders.pay(orderNo, current.amount, scenario.value);
    await router.replace({ name: "pay-result", params });
  } catch (e) {
    payError.value = message(e);
    await load();
  } finally {
    busy.value = false;
  }
}
</script>

<template>
  <nav class="breadcrumb" aria-label="面包屑导航">
    <RouterLink
      class="inline-flex items-center gap-2 hover:text-ink"
      to="/orders"
    >
      <Icon name="arrow-left" />我的订单
    </RouterLink>
  </nav>
  <section class="panel mx-auto max-w-xl space-y-5">
    <h1>{{ result ? "支付结果" : "模拟支付" }}</h1>
    <p class="notice-bar flex items-start gap-2">
      <Icon name="shield" />{{ testNotice }}
    </p>
    <p v-if="loading" role="status" class="text-muted">正在读取订单…</p>
    <div v-if="error" class="space-y-3">
      <p class="alert" role="alert">{{ error }}</p>
      <button class="btn-secondary" :disabled="loading" @click="load">
        重试
      </button>
    </div>
    <template v-else-if="order && !loading">
      <div
        class="flex flex-wrap items-center justify-between gap-3 border-y border-line py-4"
      >
        <div class="min-w-0">
          <p class="font-semibold">{{ order.title }} · {{ order.skuName }}</p>
          <p class="mt-1 font-mono text-xs text-muted">{{ order.orderNo }}</p>
        </div>
        <strong class="price text-2xl">{{ yuan(order.amount) }}</strong>
      </div>
      <p v-if="payError" class="alert" role="alert">{{ payError }}</p>
      <form
        v-if="!result && payable"
        class="space-y-5"
        @submit.prevent="submit"
      >
        <div class="flex items-center justify-between gap-3">
          <span class="inline-flex items-center gap-2 text-muted"
            ><Icon name="clock" />剩余支付时间</span
          >
          <span class="price text-xl" role="timer">{{ countdown }}</span>
        </div>
        <fieldset class="space-y-2" :disabled="busy">
          <legend class="mb-2 font-semibold">选择模拟场景</legend>
          <template v-for="option in scenarios" :key="option.value">
            <label
              v-if="option.value !== 'TIMEOUT' || order.deliveryType === 'API'"
              class="field cursor-pointer has-checked:border-ink"
            >
              <input
                v-model="scenario"
                class="h-auto! w-auto! accent-ink"
                type="radio"
                name="scenario"
                :value="option.value"
              />
              {{ option.label }}
            </label>
          </template>
        </fieldset>
        <button class="btn-primary w-full" :disabled="busy">
          {{ busy ? "模拟处理中…" : "确认模拟支付" }}
        </button>
      </form>
      <div v-else-if="resultCopy" class="space-y-3">
        <h2>{{ resultCopy.title }}</h2>
        <p class="leading-6 text-muted">{{ resultCopy.text }}</p>
      </div>
      <div class="grid gap-2 sm:flex sm:flex-wrap">
        <RouterLink
          v-if="result && payable"
          class="btn-primary"
          :to="{ name: 'pay', params }"
          >继续模拟支付</RouterLink
        >
        <RouterLink class="btn-secondary" :to="{ name: 'order-detail', params }"
          >查看订单详情</RouterLink
        >
        <RouterLink class="btn-ghost" to="/orders">返回订单列表</RouterLink>
      </div>
    </template>
  </section>
</template>

<script setup lang="ts">
import { computed, onMounted, ref } from "vue";
import { useRoute, useRouter } from "vue-router";
import {
  message,
  orders,
  payments,
  type InitiatePaymentResponse,
  type PaymentChannel,
  type PaymentChannelStatus,
} from "@shop/api-client";
import Icon from "../components/Icon.vue";
import { useOrder, useOrderClock } from "../composables/useOrder";
import { useShop } from "../shop";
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
const shop = useShop();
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

// Real payment channels (Alipay / WeChat / Manual QR)
const channels = ref<PaymentChannelStatus[]>([]);
const enabledChannels = computed(() => channels.value.filter((c) => c.enabled));
const useRealPayment = computed(() => enabledChannels.value.length > 0);
const selectedChannel = ref<PaymentChannel>("MANUAL_QR");
const initiated = ref<InitiatePaymentResponse>();

onMounted(async () => {
  channels.value = await payments.channels();
  const firstReady = enabledChannels.value.find((c) => c.configured) ?? enabledChannels.value[0];
  if (firstReady) {
    selectedChannel.value = firstReady.channel;
  }
});

// Simulated payment fallback (dev/test only)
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
        title: "支付成功，交付核验中",
        text: "订单已成功收款，当前正在核对或安排人工发货，请在订单详情查看进度，无需重复支付。",
      };
    }
    return {
      title: useRealPayment.value ? "支付成功" : "模拟支付成功",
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
      title: "支付未完成",
      text: "订单仍待支付。你可以在倒计时结束前重新发起支付。",
    };
  }
  return { title: "待支付", text: "请返回支付页选择支付方式。" };
});

async function startRealPayment() {
  const current = order.value;
  if (!current || busy.value || !canPay(current)) return;
  busy.value = true;
  payError.value = "";
  try {
    initiated.value = await payments.initiate(orderNo, selectedChannel.value);
  } catch (e) {
    payError.value = message(e);
    await load();
  } finally {
    busy.value = false;
  }
}

async function checkPaidStatus() {
  if (busy.value) return;
  busy.value = true;
  payError.value = "";
  try {
    await load();
    if (order.value?.paymentStatus === "PAID") {
      await router.replace({ name: "pay-result", params });
    } else {
      shop.notify("暂未收到到账确认，如已扫码付款请稍后再试或等待管理员核验");
    }
  } finally {
    busy.value = false;
  }
}

async function submitSimulated() {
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
    <h1>{{ result ? "支付结果" : useRealPayment ? "收银台" : "模拟支付" }}</h1>
    <p v-if="!useRealPayment" class="notice-bar flex items-start gap-2">
      <Icon name="shield" />{{ testNotice }}
    </p>
    <p v-else class="notice-bar flex items-start gap-2">
      <Icon name="shield" />请选择收款渠道完成支付；人工收款码付款后请保留单号等待管理员核验确认。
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

      <!-- Real Payment Flow -->
      <div v-if="!result && payable && useRealPayment" class="space-y-5">
        <div class="flex items-center justify-between gap-3">
          <span class="inline-flex items-center gap-2 text-muted"
            ><Icon name="clock" />剩余支付时间</span
          >
          <span class="price text-xl" role="timer">{{ countdown }}</span>
        </div>

        <form class="space-y-4" @submit.prevent="startRealPayment">
          <fieldset class="space-y-2" :disabled="busy">
            <legend class="mb-2 font-semibold">选择支付方式</legend>
            <label
              v-for="ch in enabledChannels"
              :key="ch.channel"
              class="field cursor-pointer justify-between has-checked:border-ink"
              :class="{ 'opacity-60': !ch.configured }"
            >
              <span class="inline-flex items-center gap-2">
                <input
                  v-model="selectedChannel"
                  class="h-auto! w-auto! accent-ink"
                  type="radio"
                  name="paymentChannel"
                  :value="ch.channel"
                  :disabled="!ch.configured"
                />
                <span>{{ ch.label }}</span>
              </span>
              <span class="text-xs text-muted">
                {{ !ch.configured ? "待配置" : ch.manualConfirm ? "人工核验" : "实时回调" }}
              </span>
            </label>
          </fieldset>
          <button class="btn-primary w-full" :disabled="busy">
            {{ busy ? "正在生成付款单…" : initiated ? "重新获取付款方式" : "去支付" }}
          </button>
        </form>

        <div
          v-if="initiated"
          class="space-y-3 rounded-xl border border-line p-4"
        >
          <div class="flex items-center justify-between gap-2">
            <span class="text-sm text-muted">付款单号</span>
            <button
              type="button"
              class="font-mono text-sm underline"
              @click="shop.copy(initiated.paymentNo, '付款单号')"
            >
              {{ initiated.paymentNo }}
            </button>
          </div>
          <p v-if="initiated.instructions" class="text-sm leading-6 text-muted">
            {{ initiated.instructions }}
          </p>
          <div v-if="initiated.qrImageUrl" class="flex justify-center py-2">
            <img
              :src="initiated.qrImageUrl"
              alt="收款码"
              class="max-h-56 rounded-lg border border-line object-contain"
            />
          </div>
          <div v-if="initiated.payUrl" class="space-y-2">
            <p class="text-xs text-muted">支付链接（可使用对应 App 扫码或打开）：</p>
            <p class="break-all rounded bg-black/5 p-2 font-mono text-xs">
              {{ initiated.payUrl }}
            </p>
            <button
              type="button"
              class="btn-secondary w-full"
              @click="shop.copy(initiated.payUrl, '支付链接')"
            >
              复制支付链接
            </button>
          </div>
          <button
            type="button"
            class="btn-primary w-full"
            :disabled="busy"
            @click="checkPaidStatus"
          >
            {{ busy ? "正在查询…" : "我已完成付款，刷新状态" }}
          </button>
        </div>
      </div>

      <!-- Simulated Payment Fallback (Dev/Test only) -->
      <form
        v-else-if="!result && payable"
        class="space-y-5"
        @submit.prevent="submitSimulated"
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
          >继续支付</RouterLink
        >
        <RouterLink class="btn-secondary" :to="{ name: 'order-detail', params }"
          >查看订单详情</RouterLink
        >
        <RouterLink class="btn-ghost" to="/orders">返回订单列表</RouterLink>
      </div>
    </template>
  </section>
</template>

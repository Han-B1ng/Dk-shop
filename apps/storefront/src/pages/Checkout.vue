<script setup lang="ts">
import { computed, ref } from "vue";
import { useRouter } from "vue-router";
import { message, orders } from "@shop/api-client";
import Icon from "../components/Icon.vue";
import { testNotice, yuan } from "../order-flow";
import { deliveries, useShop } from "../shop";

const shop = useShop();
const router = useRouter();
const draft = computed(() => shop.checkout);
const productLink = computed(() =>
  draft.value
    ? { name: "detail", params: { slug: draft.value.slug } }
    : { name: "products" },
);
const busy = ref(false);
const error = ref("");

async function submit() {
  const selection = draft.value;
  if (!selection || busy.value || !selection.contact.trim()) return;
  const contact = selection.contact.trim();
  busy.value = true;
  error.value = "";
  try {
    if (selection.attempt?.contact !== contact) {
      selection.attempt = { requestId: crypto.randomUUID(), contact };
    }
    const order = await orders.create({
      slug: selection.slug,
      skuName: selection.skuName,
      expectedPrice: selection.expectedPrice,
      contact,
      fields: selection.fields,
      requestId: selection.attempt.requestId,
    });
    if (shop.checkout !== selection) return;
    shop.checkout = undefined;
    await router.replace({ name: "pay", params: { orderNo: order.orderNo } });
  } catch (e) {
    error.value = message(e);
  } finally {
    busy.value = false;
  }
}
</script>

<template>
  <nav class="breadcrumb" aria-label="面包屑导航">
    <RouterLink
      class="inline-flex items-center gap-2 hover:text-ink"
      :to="productLink"
    >
      <Icon name="arrow-left" />{{ draft ? "返回商品" : "全部商品" }}
    </RouterLink>
  </nav>
  <section v-if="!draft" class="panel empty">
    <h1>确认订单</h1>
    <p class="text-muted">请从商品详情选择规格，再进入结算。</p>
    <RouterLink class="btn-primary" :to="productLink">浏览商品</RouterLink>
  </section>
  <form v-else class="mx-auto max-w-4xl space-y-5" @submit.prevent="submit">
    <header class="space-y-2">
      <h1>确认订单</h1>
      <p class="notice-bar flex items-start gap-2">
        <Icon name="shield" />{{ testNotice }}
      </p>
    </header>
    <div
      class="grid items-start gap-5 md:grid-cols-[minmax(0,1.3fr)_minmax(0,1fr)]"
    >
      <section class="panel space-y-5">
        <h2>联系与交付信息</h2>
        <label class="grid gap-2">
          <span>测试联系方式 <span class="text-danger">*</span></span>
          <input
            v-model.trim="draft.contact"
            class="field w-full"
            autocomplete="off"
            placeholder="填写测试邮箱或测试账号"
            maxlength="255"
            required
            :disabled="busy"
          />
        </label>
        <dl
          v-if="Object.keys(draft.fields).length"
          class="divide-y divide-line border-t border-line"
        >
          <div
            v-for="(value, key) in draft.fields"
            :key="key"
            class="grid gap-1 py-3 sm:grid-cols-[minmax(0,1fr)_minmax(0,2fr)]"
          >
            <dt class="text-muted">{{ draft.fieldLabels[key] }}</dt>
            <dd class="whitespace-pre-wrap">{{ value || "未填写" }}</dd>
          </div>
        </dl>
        <RouterLink
          v-if="!busy"
          class="underline underline-offset-4"
          :to="productLink"
          >修改规格或交付信息</RouterLink
        >
      </section>
      <section class="panel space-y-4">
        <h2>商品清单</h2>
        <div>
          <p class="font-semibold">{{ draft.title }}</p>
          <p class="mt-1 text-muted">
            {{ draft.skuName }} · {{ deliveries[draft.deliveryType] }} · 1 件
          </p>
        </div>
        <div
          class="flex flex-wrap items-baseline justify-between gap-2 border-t border-line pt-4"
        >
          <span class="text-muted">模拟应付</span>
          <strong class="price text-2xl">{{
            yuan(draft.expectedPrice)
          }}</strong>
        </div>
        <p v-if="error" class="alert" role="alert">{{ error }}</p>
        <button class="btn-primary w-full" :disabled="busy">
          {{ busy ? "正在创建订单…" : "提交测试订单"
          }}<Icon name="arrow-right" />
        </button>
      </section>
    </div>
  </form>
</template>

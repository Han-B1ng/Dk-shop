<script setup lang="ts">
import { computed, nextTick, onBeforeUnmount, reactive, ref, watch } from "vue";
import { api, message, read, type Models } from "@shop/api-client";
import { syncTime, useShop } from "../shop";
import { serviceRequestReceiptKey } from "../support";
import Icon from "./Icon.vue";

const props = defineProps<{ requestNo: string }>();
const shop = useShop();
type RequestView = Models["PublicServiceRequestView"];

const steps = [
  { status: "PENDING", label: "待评估" },
  { status: "QUOTED", label: "已沟通方案" },
  { status: "IN_PROGRESS", label: "开发中" },
  { status: "DELIVERED", label: "已交付" },
];
function statusLabel(status: RequestView["status"]) {
  return status === "CLOSED" ? "已关闭" : steps.find((step) => step.status === status)?.label;
}

const form = reactive({ requestNo: "", contact: "" });
const lookupBusy = ref(false);
const lookupError = ref("");
const result = ref<RequestView>();
const selectedMine = ref("");
const detailHeading = ref<HTMLElement>();
const activeStep = computed(() => steps.findIndex((step) => step.status === result.value?.status));
let lookupController: AbortController | undefined;

function cancelLookup() {
  lookupController?.abort();
  lookupBusy.value = false;
  lookupError.value = "";
  result.value = undefined;
  selectedMine.value = "";
}

async function lookup() {
  if (!form.requestNo || !form.contact) return;
  cancelLookup();
  const controller = new AbortController();
  lookupController = controller;
  lookupBusy.value = true;
  try {
    const item = await read(api.GET("/api/v1/service-requests/lookup", {
      params: { query: { requestNo: form.requestNo, contact: form.contact } },
      signal: controller.signal,
    }));
    if (!controller.signal.aborted) result.value = item;
  } catch (e) {
    if (!controller.signal.aborted) lookupError.value = message(e);
  } finally {
    if (!controller.signal.aborted) lookupBusy.value = false;
  }
}

watch(() => props.requestNo, (requestNo) => {
  cancelLookup();
  form.requestNo = requestNo.trim().toUpperCase();
  form.contact = "";
  if (!form.requestNo) return;
  try {
    const receipt = JSON.parse(sessionStorage.getItem(serviceRequestReceiptKey) || "null");
    if (receipt?.requestNo === form.requestNo && typeof receipt.contact === "string") {
      form.contact = receipt.contact;
      void lookup();
    }
  } catch {
    // The form also accepts manual lookup when session storage is unavailable.
  }
}, { immediate: true });
onBeforeUnmount(cancelLookup);

const mine = ref<RequestView[]>([]);
const mineBusy = ref(false);
const mineError = ref("");
watch(() => shop.user.username, async (username, _previous, onCleanup) => {
  mine.value = [];
  mineError.value = "";
  mineBusy.value = Boolean(username);
  if (selectedMine.value) {
    result.value = undefined;
    selectedMine.value = "";
  }
  if (!username) return;

  const controller = new AbortController();
  onCleanup(() => controller.abort());
  try {
    const items = await read(api.GET("/api/v1/service-requests/mine", { signal: controller.signal }));
    if (!controller.signal.aborted) mine.value = items;
  } catch (e) {
    if (!controller.signal.aborted) mineError.value = message(e);
  } finally {
    if (!controller.signal.aborted) mineBusy.value = false;
  }
}, { immediate: true });

async function openMine(item: RequestView) {
  cancelLookup();
  selectedMine.value = item.requestNo;
  result.value = item;
  await nextTick();
  detailHeading.value?.focus();
}
</script>

<template>
  <div class="grid gap-4">
    <section class="panel space-y-3">
      <h2 class="text-base font-semibold">凭单号查询</h2>
      <form class="grid gap-3 sm:grid-cols-[1fr_1fr_auto] sm:items-end"
        @submit.prevent="lookup">
        <label class="grid gap-1.5 text-sm">
          需求单号
          <input v-model.trim="form.requestNo" class="field w-full font-mono" required
            maxlength="32" placeholder="SR-…" />
        </label>
        <label class="grid gap-1.5 text-sm">
          提交时留下的联系方式
          <input v-model.trim="form.contact" class="field w-full" required maxlength="160" />
        </label>
        <button type="submit" class="btn-primary" :disabled="lookupBusy">
          <Icon name="search" />{{ lookupBusy ? "查询中…" : "查询进度" }}
        </button>
      </form>
      <p v-if="lookupError" class="alert" role="alert">{{ lookupError }}</p>
    </section>

    <article v-if="result" class="panel space-y-4" aria-labelledby="request-detail-title">
      <header class="flex flex-wrap items-center justify-between gap-2">
        <h2 id="request-detail-title" ref="detailHeading" tabindex="-1" class="break-words font-semibold">
          {{ result.serviceTitle }}
        </h2>
        <span class="support-badge" :class="result.status === 'CLOSED' ? 'is-warn' : 'is-custom'">
          {{ statusLabel(result.status) }}
        </span>
      </header>
      <div class="flex flex-wrap gap-x-4 gap-y-1 text-xs text-muted">
        <span class="font-mono">{{ result.requestNo }}</span>
        <span>提交于 {{ syncTime(result.createdAt) }}</span>
        <span>更新于 {{ syncTime(result.updatedAt) }}</span>
      </div>
      <ol class="grid grid-cols-4" aria-label="定制进度">
        <li v-for="(step, index) in steps" :key="step.status" class="step text-xs"
          :class="{ 'is-reached': index <= activeStep }"
          :aria-current="index === activeStep ? 'step' : undefined">
          <span class="step-number">0{{ index + 1 }}</span>
          <span>{{ step.label }}</span>
        </li>
      </ol>
      <p class="whitespace-pre-wrap break-words text-sm leading-6">{{ result.detail }}</p>
      <section class="reply space-y-2 rounded-xl border border-line-strong p-4">
        <h3 class="text-sm font-semibold">站长方案与进度回复</h3>
        <p class="whitespace-pre-wrap break-words text-sm leading-6">
          {{ result.adminReply || "已收到需求，评估后将在此更新并通过你留下的联系方式沟通。" }}
        </p>
        <a class="btn-secondary" :href="shop.contact('定制需求 ' + result.requestNo)"
          target="_blank" rel="noopener">
          附上单号去 Telegram 沟通 <Icon name="arrow-up-right" />
        </a>
      </section>
    </article>

    <section v-if="shop.user.username" class="panel space-y-3">
      <h2 class="text-base font-semibold">我的定制需求</h2>
      <p v-if="mineBusy" class="text-sm text-muted" role="status">正在加载需求单…</p>
      <p v-else-if="mineError" class="alert" role="alert">{{ mineError }}</p>
      <p v-else-if="!mine.length" class="text-sm text-muted">还没有提交过定制需求。</p>
      <div v-else class="grid gap-2 sm:grid-cols-2">
        <button v-for="item in mine" :key="item.requestNo" type="button"
          class="support-list-item" :class="{ 'is-active': result?.requestNo === item.requestNo }"
          :aria-pressed="result?.requestNo === item.requestNo" @click="openMine(item)">
          <span class="support-list-title">
            <span class="break-words">{{ item.serviceTitle }}</span>
            <span class="support-badge is-custom">{{ statusLabel(item.status) }}</span>
          </span>
          <span class="support-list-meta font-mono">{{ item.requestNo }}</span>
        </button>
      </div>
    </section>

    <RouterLink v-if="!result || (shop.user.username && !mine.length)"
      class="section-hint justify-self-start" to="/services">
      前往定制服务页发起新需求 <Icon name="arrow-right" />
    </RouterLink>
  </div>
</template>

<style scoped>
.reply {
  background: var(--brushed), var(--material);
}
.step {
  display: grid;
  justify-items: center;
  gap: 0.4rem;
  padding: 0.6rem 0.2rem 0;
  border-top: 2px solid var(--line);
  color: var(--muted);
  text-align: center;
}
.step.is-reached {
  border-color: var(--button);
  color: var(--text);
}
.step-number {
  font-variant-numeric: tabular-nums;
}
.step[aria-current="step"] {
  font-weight: 700;
}
</style>

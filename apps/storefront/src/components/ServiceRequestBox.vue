<script setup lang="ts">
import { onMounted, reactive, ref, watch } from "vue";
import { api, read, message, type Models } from "@shop/api-client";
import { useShop } from "../shop";
import Icon from "./Icon.vue";

const props = defineProps<{
  productSlug?: string;
  defaultTitle?: string;
}>();

const shop = useShop();
const mode = ref<"submit" | "lookup">("submit");
const busy = ref(false);
const error = ref("");
const created = ref<Models["CreateServiceRequestResponse"]>();

const form = reactive({
  serviceTitle: props.defaultTitle || "",
  contactInfo: "",
  budgetRange: "3000 - 8000 元",
  expectedTimeline: "2 周内",
  detail: "",
});

watch(
  () => props.defaultTitle,
  (val) => {
    if (val && !form.serviceTitle) form.serviceTitle = val;
  },
);

const budgetOptions = [
  "1000 元以内（轻量工具/脚本）",
  "1000 - 3000 元",
  "3000 - 8000 元",
  "8000 元以上（完整项目）",
  "待沟通评估",
];

const timelineOptions = ["3 - 7 天（加急）", "2 周内", "1 个月内", "时间灵活"];

const statusLabels: Record<string, string> = {
  PENDING: "待评估",
  QUOTED: "已报价",
  IN_PROGRESS: "开发中",
  DELIVERED: "已交付",
  CLOSED: "已关闭",
};

async function submit() {
  if (busy.value) return;
  error.value = "";
  busy.value = true;
  try {
    const res = await read(
      api.POST("/api/v1/service-requests", {
        body: {
          productSlug: props.productSlug || undefined,
          serviceTitle: form.serviceTitle.trim(),
          contactInfo: form.contactInfo.trim(),
          budgetRange: form.budgetRange || undefined,
          expectedTimeline: form.expectedTimeline || undefined,
          detail: form.detail.trim(),
        },
      }),
    );
    created.value = res;
    lookupForm.requestNo = res.requestNo;
    lookupForm.contact = form.contactInfo.trim();
    form.detail = "";
    shop.notify("需求单已提交：" + res.requestNo);
    if (shop.user.username) void loadMine();
  } catch (e) {
    error.value = message(e);
  } finally {
    busy.value = false;
  }
}

const lookupForm = reactive({
  requestNo: "",
  contact: "",
});
const lookupBusy = ref(false);
const lookupError = ref("");
const lookupResult = ref<Models["PublicServiceRequestView"]>();

async function lookup() {
  if (lookupBusy.value) return;
  lookupError.value = "";
  lookupResult.value = undefined;
  lookupBusy.value = true;
  try {
    lookupResult.value = await read(
      api.GET("/api/v1/service-requests/lookup", {
        params: {
          query: {
            requestNo: lookupForm.requestNo.trim(),
            contact: lookupForm.contact.trim(),
          },
        },
      }),
    );
  } catch (e) {
    lookupError.value = message(e);
  } finally {
    lookupBusy.value = false;
  }
}

const mine = ref<Models["PublicServiceRequestView"][]>([]);
async function loadMine() {
  if (!shop.user.username) return;
  try {
    mine.value = await read(api.GET("/api/v1/service-requests/mine"));
  } catch {
    // ignore
  }
}

onMounted(() => {
  if (shop.user.username) void loadMine();
});
watch(
  () => shop.user.username,
  (u) => {
    if (u) void loadMine();
    else mine.value = [];
  },
);

function formatTime(iso: string) {
  try {
    return new Date(iso).toLocaleString("zh-CN", {
      month: "2-digit",
      day: "2-digit",
      hour: "2-digit",
      minute: "2-digit",
    });
  } catch {
    return iso;
  }
}
</script>

<template>
  <div class="panel space-y-5">
    <div class="flex flex-wrap items-center justify-between gap-3 border-b border-line pb-4">
      <div>
        <p class="micro">IN-SITE SERVICE REQUEST</p>
        <h3 class="mt-1 text-lg font-semibold">站内定制需求单与进度查询</h3>
      </div>
      <div class="flex flex-wrap gap-2">
        <button
          type="button"
          class="pill"
          :aria-pressed="mode === 'submit'"
          @click="mode = 'submit'"
        >
          提交需求单
        </button>
        <button
          type="button"
          class="pill"
          :aria-pressed="mode === 'lookup'"
          @click="mode = 'lookup'"
        >
          查询进度
        </button>
      </div>
    </div>

    <div v-if="mode === 'submit'" class="space-y-4">
      <div
        v-if="created"
        class="rounded-xl border border-line-strong bg-line/40 p-4 space-y-3"
        role="status"
      >
        <div class="flex flex-wrap items-center justify-between gap-2">
          <span class="text-sm font-semibold">需求单已生成</span>
          <span class="font-mono text-sm font-semibold">{{ created.requestNo }}</span>
        </div>
        <p class="text-xs leading-5 text-muted">
          请妥善保存此需求单号与提交时留下的联系方式，可随时切换到「查询进度」查看报价与排期回复；如需加急可直接通过
          Telegram 附上单号联系。
        </p>
        <div class="flex flex-wrap gap-2">
          <button
            type="button"
            class="btn-secondary"
            @click="shop.copy(created.requestNo, '需求单号')"
          >
            <Icon name="copy" />复制单号
          </button>
          <a
            class="btn-primary"
            :href="shop.contact('定制需求 ' + created.requestNo)"
            target="_blank"
            rel="noopener"
          >
            <Icon name="telegram" />Telegram 跟进<Icon name="arrow-up-right" />
          </a>
          <button type="button" class="btn-ghost" @click="mode = 'lookup'">
            查看进度
          </button>
        </div>
      </div>

      <form class="grid gap-4" @submit.prevent="submit">
        <div class="grid gap-4 sm:grid-cols-2">
          <label class="grid gap-1.5 text-sm">
            <span>需求主题 <span class="text-danger">*</span></span>
            <input
              v-model="form.serviceTitle"
              class="field w-full"
              maxlength="120"
              required
              placeholder="例如：个人作品集网站 / AI 客服助手 / 接口自动化"
            />
          </label>
          <label class="grid gap-1.5 text-sm">
            <span>联系方式（Telegram / 微信 / 邮箱）<span class="text-danger">*</span></span>
            <input
              v-model="form.contactInfo"
              class="field w-full"
              maxlength="160"
              required
              placeholder="例如：@your_handle 或 email@example.com"
            />
          </label>
        </div>

        <div class="grid gap-4 sm:grid-cols-2">
          <label class="grid gap-1.5 text-sm">
            <span>预算范围</span>
            <select v-model="form.budgetRange" class="field w-full">
              <option v-for="b in budgetOptions" :key="b" :value="b">{{ b }}</option>
            </select>
          </label>
          <label class="grid gap-1.5 text-sm">
            <span>期望周期</span>
            <select v-model="form.expectedTimeline" class="field w-full">
              <option v-for="t in timelineOptions" :key="t" :value="t">{{ t }}</option>
            </select>
          </label>
        </div>

        <label class="grid gap-1.5 text-sm">
          <span>需求描述 <span class="text-danger">*</span></span>
          <textarea
            v-model="form.detail"
            class="field w-full py-3"
            rows="4"
            minlength="6"
            maxlength="4000"
            required
            placeholder="请简述使用场景、核心功能、参考链接或已有接口文档（切勿填写密码或密钥）"
          ></textarea>
        </label>

        <p v-if="error" class="alert" role="alert">{{ error }}</p>

        <div class="flex flex-wrap items-center gap-3">
          <button type="submit" class="btn-primary" :disabled="busy">
            <Icon name="check" />{{ busy ? "正在提交…" : "提交定制需求单" }}
          </button>
          <a
            class="btn-secondary"
            :href="shop.contact(form.serviceTitle || '定制服务')"
            target="_blank"
            rel="noopener"
          >
            <Icon name="telegram" />直接 Telegram 沟通<Icon name="arrow-up-right" />
          </a>
        </div>
      </form>
    </div>

    <div v-else class="space-y-4">
      <form class="grid gap-3 sm:grid-cols-[1fr_1fr_auto]" @submit.prevent="lookup">
        <input
          v-model="lookupForm.requestNo"
          class="field w-full font-mono"
          maxlength="32"
          required
          placeholder="需求单号，如 SR-20261221-XXXX"
          aria-label="需求单号"
        />
        <input
          v-model="lookupForm.contact"
          class="field w-full"
          maxlength="160"
          required
          placeholder="提交时填写的联系方式"
          aria-label="联系方式"
        />
        <button type="submit" class="btn-primary" :disabled="lookupBusy">
          <Icon name="search" />{{ lookupBusy ? "查询中…" : "查询" }}
        </button>
      </form>

      <p v-if="lookupError" class="alert" role="alert">{{ lookupError }}</p>

      <div
        v-if="lookupResult"
        class="rounded-xl border border-line-strong bg-line/30 p-4 space-y-3"
      >
        <div class="flex flex-wrap items-center justify-between gap-2">
          <strong class="text-base">{{ lookupResult.serviceTitle }}</strong>
          <span class="pill" aria-pressed="true">
            {{ statusLabels[lookupResult.status] || lookupResult.status }}
          </span>
        </div>
        <div class="flex flex-wrap gap-x-4 gap-y-1 text-xs text-muted">
          <span class="font-mono">{{ lookupResult.requestNo }}</span>
          <span v-if="lookupResult.budgetRange">预算：{{ lookupResult.budgetRange }}</span>
          <span v-if="lookupResult.expectedTimeline">周期：{{ lookupResult.expectedTimeline }}</span>
          <span>提交于 {{ formatTime(lookupResult.createdAt) }}</span>
        </div>
        <p class="whitespace-pre-wrap text-sm leading-6 text-muted">{{ lookupResult.detail }}</p>
        <div
          v-if="lookupResult.adminReply"
          class="rounded-lg border border-line bg-panel p-3 space-y-1"
        >
          <p class="micro">QUOTE &amp; REPLY · 管理员回复</p>
          <p class="whitespace-pre-wrap text-sm leading-6">{{ lookupResult.adminReply }}</p>
        </div>
        <p v-else class="text-xs text-muted">尚未收到报价回复，通常会在 24 小时内评估并更新。</p>
      </div>

      <div v-if="mine.length" class="border-t border-line pt-4 space-y-2">
        <p class="micro">MY REQUESTS · 我提交的需求单（{{ mine.length }}）</p>
        <div class="grid gap-2">
          <div
            v-for="item in mine"
            :key="item.requestNo"
            class="rounded-lg border border-line p-3 space-y-1.5"
          >
            <div class="flex flex-wrap items-center justify-between gap-2 text-sm">
              <span class="font-medium">{{ item.serviceTitle }}</span>
              <span class="font-mono text-xs text-muted">
                {{ item.requestNo }} · {{ statusLabels[item.status] || item.status }}
              </span>
            </div>
            <p v-if="item.adminReply" class="text-xs text-ink">
              回复：{{ item.adminReply }}
            </p>
          </div>
        </div>
      </div>
    </div>
  </div>
</template>

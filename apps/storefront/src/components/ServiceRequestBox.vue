<script setup lang="ts">
import { reactive, ref, watch } from "vue";
import { api, read, message, type Models } from "@shop/api-client";
import { useShop } from "../shop";
import { serviceRequestReceiptKey } from "../support";
import { trackEvent } from "../analytics";
import Icon from "./Icon.vue";

const props = defineProps<{
  productSlug?: string;
  defaultTitle?: string;
}>();

const shop = useShop();
const busy = ref(false);
const error = ref("");
const created = ref<Models["CreateServiceRequestResponse"]>();
const directions = ["网站定制", "接口与自动化", "AI 助手定制", "其他定制"];
const form = reactive({
  serviceTitle: props.defaultTitle || "",
  contactInfo: "",
  detail: "",
});

watch(() => props.defaultTitle, (title, previous) => {
  if (!form.serviceTitle || form.serviceTitle === previous) form.serviceTitle = title || "";
});

async function submit() {
  if (busy.value) return;
  error.value = "";
  busy.value = true;
  const contact = form.contactInfo.trim();
  try {
    const res = await read(
      api.POST("/api/v1/service-requests", {
        body: {
          productSlug: props.productSlug || undefined,
          serviceTitle: form.serviceTitle.trim(),
          contactInfo: contact,
          detail: form.detail.trim(),
        },
      }),
    );
    created.value = res;
    trackEvent({
      eventType: "INQUIRY_CLICK",
      route: props.productSlug ? "detail" : "services",
      productSlug: props.productSlug || undefined,
      productTitle: form.serviceTitle.trim() || "定制服务需求",
    });
    form.detail = "";
    try {
      sessionStorage.setItem(serviceRequestReceiptKey, JSON.stringify({ requestNo: res.requestNo, contact }));
    } catch {
      // The receipt stays available when browser storage is disabled.
    }
  } catch (e) {
    error.value = message(e);
  } finally {
    busy.value = false;
  }
}
</script>

<template>
  <div class="panel space-y-5">
    <div v-if="created" class="receipt space-y-3 rounded-xl border border-line-strong p-4">
      <p role="status" class="flex flex-wrap items-center gap-x-3 gap-y-1">
        <span class="text-sm text-muted">需求已提交</span>
        <strong class="font-mono">{{ created.requestNo }}</strong>
      </p>
      <p class="text-sm text-muted">请保存单号和提交时填写的联系方式，查询进度时会用到。</p>
      <div class="flex flex-wrap gap-2">
        <RouterLink
          class="btn-primary"
          :to="{ path: '/support', query: { tab: 'progress', request: created.requestNo } }"
        >
          查看需求进度 <Icon name="arrow-right" />
        </RouterLink>
        <button type="button" class="btn-secondary" @click="shop.copy(created.requestNo, '需求单号')">
          <Icon name="copy" />复制单号
        </button>
        <a
          class="btn-ghost"
          :href="shop.contact('定制需求 ' + created.requestNo)"
          target="_blank"
          rel="noopener"
        >
          Telegram 附上单号沟通 <Icon name="arrow-up-right" />
        </a>
      </div>
    </div>

    <form class="grid gap-4" @submit.prevent="submit">
      <div class="grid gap-4 sm:grid-cols-2">
        <label class="grid gap-1.5 text-sm">
          <span>需求方向</span>
          <input v-model.trim="form.serviceTitle" class="field w-full" maxlength="120" required
            placeholder="例如：个人作品集网站" />
        </label>
        <label class="grid gap-1.5 text-sm">
          <span>联系方式（Telegram / 微信 / 邮箱）</span>
          <input v-model.trim="form.contactInfo" class="field w-full" maxlength="160" required
            placeholder="例如：@your_handle 或 email@example.com" />
        </label>
      </div>
      <div v-if="!defaultTitle" class="flex flex-wrap gap-2" role="group" aria-label="快捷选择需求方向">
        <button v-for="direction in directions" :key="direction" type="button" class="pill"
          :aria-pressed="form.serviceTitle === direction" @click="form.serviceTitle = direction">
          {{ direction }}
        </button>
      </div>
      <label class="grid gap-1.5 text-sm">
        <span>需求简述</span>
        <textarea v-model.trim="form.detail" class="field w-full py-3" rows="4" minlength="6"
          maxlength="4000" required placeholder="简述使用场景、核心诉求或参考链接。请勿填写密码或密钥。" />
      </label>
      <p v-if="error" class="alert" role="alert">{{ error }}</p>
      <div>
        <button type="submit" class="btn-primary" :disabled="busy">
          <Icon name="check" />{{ busy ? "正在提交…" : "提交定制需求单" }}
        </button>
      </div>
    </form>
  </div>
</template>

<style scoped>
.receipt {
  background: var(--brushed), var(--material);
}
</style>

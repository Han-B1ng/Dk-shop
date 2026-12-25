<script setup lang="ts">
import { useRouter } from "vue-router";
import type {
  SupportMessageMetadata,
  SupportTicketDraftCard,
} from "@shop/api-client";
import { useShop } from "../shop";
import { ticketTypeLabels, useSupport } from "../support";

defineProps<{
  metadata: SupportMessageMetadata;
}>();

const shop = useShop();
const supportStore = useSupport();
const router = useRouter();

async function handleDraftAction(draft: SupportTicketDraftCard) {
  if (draft.createdTicketNo) {
    supportStore.closeDrawer();
    await router.push({
      name: "support",
      query: { tab: "tickets", ticket: draft.createdTicketNo },
    });
    return;
  }
  supportStore.pendingDraft = draft;
  supportStore.closeDrawer();
  if (!shop.user.username) {
    await router.push({
      name: "login",
      query: { redirect: "/support?tab=tickets&new=1" },
    });
    return;
  }
  await router.push({
    name: "support",
    query: { tab: "tickets", new: "1" },
  });
}

function telegramLink(base: string, text: string) {
  try {
    const url = new URL(base || "https://t.me/HAN_B1NG");
    url.searchParams.set("text", text);
    return url.href;
  } catch {
    return "https://t.me/HAN_B1NG";
  }
}
</script>

<template>
  <div
    v-if="
      metadata.products?.length ||
      metadata.comparisons?.length ||
      metadata.ticketDraft ||
      metadata.handoff
    "
    class="support-cards"
  >
    <!-- Product Cards -->
    <div
      v-for="item in metadata.products"
      :key="item.slug"
      class="support-card"
    >
      <div class="support-card-row">
        <RouterLink
          class="support-card-title"
          :to="`/products/${item.slug}`"
          @click="supportStore.closeDrawer()"
        >
          {{ item.title }}
        </RouterLink>
        <span class="support-card-price">
          {{
            item.pricingType === "CUSTOM"
              ? "按需求报价"
              : item.minPrice != null
                ? `¥${Number(item.minPrice).toFixed(2)}${item.skus.length > 1 ? " 起" : ""}`
                : "咨询报价"
          }}
        </span>
      </div>
      <p class="support-card-desc">{{ item.summary }}</p>
      <div v-if="item.skus.length" class="support-card-actions">
        <span
          v-for="sku in item.skus.slice(0, 3)"
          :key="sku.name"
          class="support-badge"
        >
          {{ sku.name }} · ¥{{ Number(sku.price).toFixed(2) }}
        </span>
      </div>
    </div>

    <!-- SKU Comparison Table -->
    <div v-if="metadata.comparisons?.length" class="support-card">
      <div class="support-card-row">
        <strong class="support-card-title">规格与前台展示价对比</strong>
      </div>
      <table class="support-compare-table">
        <thead>
          <tr>
            <th>商品</th>
            <th>规格</th>
            <th>展示价</th>
          </tr>
        </thead>
        <tbody>
          <tr
            v-for="(row, idx) in metadata.comparisons.slice(0, 6)"
            :key="`${row.productSlug}-${row.skuName}-${idx}`"
          >
            <td>
              <RouterLink
                class="support-card-title"
                :to="`/products/${row.productSlug}`"
                @click="supportStore.closeDrawer()"
              >
                {{ row.productTitle }}
              </RouterLink>
            </td>
            <td>{{ row.skuName }}</td>
            <td class="support-card-price">
              {{ row.price != null ? `¥${Number(row.price).toFixed(2)}` : "按需求报价" }}
            </td>
          </tr>
        </tbody>
      </table>
    </div>

    <!-- Ticket / Request Draft Card -->
    <div v-if="metadata.ticketDraft" class="support-card">
      <div class="support-card-row">
        <strong class="support-card-title">{{
          metadata.ticketDraft.subject
        }}</strong>
        <span class="support-badge is-custom">
          {{ ticketTypeLabels[metadata.ticketDraft.ticketType] }}
        </span>
      </div>
      <p class="support-card-desc">{{ metadata.ticketDraft.details }}</p>
      <div class="support-card-actions">
        <button
          type="button"
          class="support-primary-btn"
          @click="handleDraftAction(metadata.ticketDraft)"
        >
          <template v-if="metadata.ticketDraft.createdTicketNo">
            查看工单 {{ metadata.ticketDraft.createdTicketNo }}
          </template>
          <template v-else-if="!shop.user.username">
            登录后提交工单
          </template>
          <template v-else> 前往确认提交工单 </template>
        </button>
      </div>
    </div>

    <!-- Human Handoff Card -->
    <div v-if="metadata.handoff" class="support-card">
      <div class="support-card-row">
        <strong class="support-card-title">人工客服与私信付款入口</strong>
        <span class="support-badge is-ok">人工直连</span>
      </div>
      <p class="support-card-desc">
        当前商城采用前台展示售价 + 私信沟通付款模式，复制下方模板联系店主可更快核对需求：
      </p>
      <div class="support-card-actions">
        <a
          v-if="metadata.handoff.telegram"
          class="support-primary-btn"
          :href="
            telegramLink(
              metadata.handoff.telegram,
              metadata.handoff.suggestedText,
            )
          "
          target="_blank"
          rel="noopener"
        >
          Telegram 私信 ↗
        </a>
        <button
          v-if="metadata.handoff.wechat"
          type="button"
          class="support-ghost-btn"
          @click="shop.copy(metadata.handoff.wechat, '微信号')"
        >
          复制微信: {{ metadata.handoff.wechat }}
        </button>
        <button
          v-if="metadata.handoff.email"
          type="button"
          class="support-ghost-btn"
          @click="shop.copy(metadata.handoff.email, '邮箱')"
        >
          复制邮箱
        </button>
        <button
          type="button"
          class="support-ghost-btn"
          @click="shop.copy(metadata.handoff.suggestedText, '咨询模板')"
        >
          复制咨询模板
        </button>
      </div>
    </div>
  </div>
</template>

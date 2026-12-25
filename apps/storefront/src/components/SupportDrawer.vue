<script setup lang="ts">
import { nextTick, ref, watch } from "vue";
import { useRoute } from "vue-router";
import { useShop, syncTime } from "../shop";
import { useSupport } from "../support";
import Icon from "./Icon.vue";
import SupportMessageCards from "./SupportMessageCards.vue";

const route = useRoute();
const shop = useShop();
const supportStore = useSupport();

const input = ref("");
const listEl = ref<HTMLElement>();

const quickPrompts = [
  "推荐几款热门商品",
  "帮我对比规格和价格",
  "我想提交代充/定制需求",
  "转人工私信怎么付款",
];

function scrollToBottom() {
  nextTick(() => {
    if (listEl.value) {
      listEl.value.scrollTop = listEl.value.scrollHeight;
    }
  });
}

watch(
  () => [
    supportStore.activeSession?.messages.length,
    supportStore.streamingText.length,
    supportStore.streamingSteps.length,
  ],
  () => {
    if (supportStore.drawerOpen) scrollToBottom();
  },
);

watch(
  () => supportStore.drawerOpen,
  (open) => {
    if (open) scrollToBottom();
  },
);

watch(
  () => shop.user.username,
  (username) => {
    if (username) {
      void supportStore.claimGuestSessionIfNeeded();
    }
  },
);

async function submit(prompt?: string) {
  const text = (prompt ?? input.value).trim();
  if (!text || supportStore.sending) return;
  if (!prompt) input.value = "";
  await supportStore.sendMessage(text, route.path);
  scrollToBottom();
}

function toggle() {
  if (supportStore.drawerOpen) supportStore.closeDrawer();
  else supportStore.openDrawer(route.path);
}
</script>

<template>
  <!-- Hide floating drawer on the dedicated /support page to avoid duplicate chat windows -->
  <template v-if="route.name !== 'support'">
    <button
      type="button"
      class="support-fab"
      :aria-expanded="supportStore.drawerOpen"
      aria-label="打开智能客服"
      @click="toggle"
    >
      <span class="support-fab-dot" aria-hidden="true"></span>
      <span>{{ supportStore.drawerOpen ? "收起客服" : "智能客服" }}</span>
    </button>

    <section
      v-if="supportStore.drawerOpen"
      class="support-drawer"
      aria-label="智能客服对话框"
    >
      <header class="support-drawer-head">
        <div class="support-drawer-title">
          <strong>
            <span>智能客服</span>
            <span class="support-badge is-ok">
              {{
                supportStore.status?.aiMode === "DEEPSEEK"
                  ? "DeepSeek"
                  : "在线助手"
              }}
            </span>
          </strong>
          <span>
            {{
              shop.user.username
                ? `已登录 · ${shop.user.username}`
                : "游客免登录咨询 · 提交工单需登录"
            }}
          </span>
        </div>

        <div class="support-drawer-actions">
          <button
            type="button"
            class="support-ghost-btn"
            title="新建会话"
            :disabled="supportStore.loadingSession"
            @click="supportStore.startNewSession(route.path)"
          >
            新会话
          </button>
          <RouterLink
            class="support-ghost-btn"
            to="/support"
            title="进入完整客服中心查看历史会话与工单"
            @click="supportStore.closeDrawer()"
          >
            客服中心 ↗
          </RouterLink>
          <button
            type="button"
            class="support-ghost-btn"
            aria-label="关闭客服窗口"
            @click="supportStore.closeDrawer()"
          >
            <Icon name="close" />
          </button>
        </div>
      </header>

      <div ref="listEl" class="support-messages">
        <div
          v-if="supportStore.loadingSession && !supportStore.activeSession"
          class="support-empty"
        >
          正在连接智能客服…
        </div>
        <template v-else-if="supportStore.activeSession">
          <div
            v-for="msg in supportStore.activeSession.messages"
            :key="msg.id"
            class="support-msg"
            :class="msg.role === 'USER' ? 'is-user' : 'is-assistant'"
          >
            <div class="support-bubble">{{ msg.content }}</div>
            <SupportMessageCards
              v-if="msg.role === 'ASSISTANT' && msg.metadata"
              :metadata="msg.metadata"
            />
            <span class="support-msg-time">{{ syncTime(msg.createdAt) }}</span>
          </div>
          <div v-if="supportStore.sending" class="support-msg is-assistant">
            <div v-if="supportStore.streamingSteps.length" class="support-progress-steps">
              <span
                v-for="(s, idx) in supportStore.streamingSteps"
                :key="`${s.step}-${idx}`"
                class="support-step"
                :class="{ 'is-done': s.done }"
              >
                <span class="support-step-icon">{{ s.done ? "✓" : "⟳" }}</span>
                <span>{{ s.label }}</span>
              </span>
            </div>
            <div v-if="supportStore.streamingText" class="support-bubble is-streaming">
              {{ supportStore.streamingText }}
            </div>
          </div>
        </template>
      </div>

      <div class="support-quick-prompts">
        <button
          v-for="prompt in quickPrompts"
          :key="prompt"
          type="button"
          class="support-chip"
          :disabled="supportStore.sending"
          @click="submit(prompt)"
        >
          {{ prompt }}
        </button>
      </div>

      <form class="support-composer" @submit.prevent="submit()">
        <input
          v-model="input"
          type="text"
          maxlength="2000"
          placeholder="问商品、比规格、代充需求或输入「转人工」…"
          :disabled="supportStore.sending"
        />
        <button
          v-if="supportStore.sending"
          type="button"
          class="support-ghost-btn"
          @click="supportStore.stopGenerating()"
        >
          停止
        </button>
        <button
          v-else
          type="submit"
          class="support-primary-btn"
          :disabled="!input.trim()"
        >
          发送
        </button>
      </form>
    </section>
  </template>
</template>

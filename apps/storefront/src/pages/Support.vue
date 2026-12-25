<script setup lang="ts">
import { computed, nextTick, onMounted, reactive, ref, watch } from "vue";
import { useRoute, useRouter } from "vue-router";
import type {
  SupportContactChannel,
  SupportTicketType,
} from "@shop/api-client";
import { syncTime, useShop } from "../shop";
import {
  kbCategoryLabels,
  ticketStatusLabels,
  ticketTypeLabels,
  useSupport,
} from "../support";
import SupportMessageCards from "../components/SupportMessageCards.vue";

import ServiceRequestProgress from "../components/ServiceRequestProgress.vue";

const route = useRoute();
const router = useRouter();
const shop = useShop();
const supportStore = useSupport();

type Tab = "chat" | "tickets" | "progress" | "kb";
const requestNo = computed(() => typeof route.query.request === "string" ? route.query.request : "");
const tab = ref<Tab>(requestNo.value || route.query.tab === "progress" ? "progress" : "chat");
const chatInput = ref("");
const chatListEl = ref<HTMLElement>();
const kbQuery = ref("");
const creatingTicket = ref(false);
const replyInput = ref("");

const ticketForm = reactive<{
  ticketType: SupportTicketType;
  subject: string;
  productSlug: string;
  skuName: string;
  contactChannel: SupportContactChannel;
  contactValue: string;
  details: string;
}>({
  ticketType: "TOPUP_REQUEST",
  subject: "",
  productSlug: "",
  skuName: "",
  contactChannel: "TELEGRAM",
  contactValue: "",
  details: "",
});

const loggedIn = computed(() => Boolean(shop.user.username));

function scrollToBottom() {
  nextTick(() => {
    if (chatListEl.value) {
      chatListEl.value.scrollTop = chatListEl.value.scrollHeight;
    }
  });
}

function applyDraftIfPresent() {
  const draft = supportStore.pendingDraft;
  if (!draft) return;
  ticketForm.ticketType = draft.ticketType;
  ticketForm.subject = draft.subject;
  ticketForm.productSlug = draft.productSlug || "";
  ticketForm.skuName = draft.skuName || "";
  ticketForm.details = draft.details;
  creatingTicket.value = true;
}

function resetTicketForm() {
  ticketForm.ticketType = "TOPUP_REQUEST";
  ticketForm.subject = "";
  ticketForm.productSlug = "";
  ticketForm.skuName = "";
  ticketForm.contactChannel = "TELEGRAM";
  ticketForm.contactValue = "";
  ticketForm.details = "";
}

async function syncFromQuery() {
  const qTab = route.query.tab;
  if (requestNo.value || qTab === "progress") {
    tab.value = "progress";
    return;
  }
  tab.value = qTab === "tickets" || qTab === "kb" ? qTab : "chat";
  if (route.query.new === "1" && loggedIn.value) {
    tab.value = "tickets";
    applyDraftIfPresent();
    creatingTicket.value = true;
  }
  if (typeof route.query.ticket === "string" && loggedIn.value) {
    tab.value = "tickets";
    creatingTicket.value = false;
    await supportStore.openTicket(route.query.ticket);
  }
}

async function switchTab(next: Tab) {
  tab.value = next;
  await router.replace({ query: { tab: next } });
  if (next === "tickets" && loggedIn.value) {
    await supportStore.loadTickets();
  } else if (next === "kb" && !supportStore.kbArticles.length) {
    await supportStore.loadKb();
  } else if (next === "chat") {
    await supportStore.loadSessions();
    await supportStore.ensureActiveSession("/support");
    scrollToBottom();
  }
}

async function sendChat() {
  const text = chatInput.value.trim();
  if (!text || supportStore.sending) return;
  chatInput.value = "";
  await supportStore.sendMessage(text, "/support");
  scrollToBottom();
}

async function submitTicket() {
  if (!ticketForm.subject.trim() || !ticketForm.details.trim()) return;
  const created = await supportStore.createTicket({
    ticketType: ticketForm.ticketType,
    subject: ticketForm.subject.trim(),
    details: ticketForm.details.trim(),
    productSlug: ticketForm.productSlug.trim() || null,
    skuName: ticketForm.skuName.trim() || null,
    contactChannel: ticketForm.contactChannel,
    contactValue: ticketForm.contactValue.trim() || null,
  });
  if (created) {
    creatingTicket.value = false;
    resetTicketForm();
  }
}

async function sendTicketReply() {
  if (!supportStore.activeTicket || !replyInput.value.trim()) return;
  const updated = await supportStore.replyTicket(
    supportStore.activeTicket.ticketNo,
    replyInput.value,
  );
  if (updated) replyInput.value = "";
}

function statusClass(status: string) {
  if (status === "RESOLVED" || status === "CLOSED") return "is-ok";
  if (status === "WAITING_USER") return "is-warn";
  return "is-custom";
}

onMounted(async () => {
  await shop.init();
  await supportStore.loadStatus();
  if (loggedIn.value) {
    await supportStore.claimGuestSessionIfNeeded();
  }
  await Promise.all([
    supportStore.loadSessions(),
    supportStore.loadKb(),
    loggedIn.value ? supportStore.loadTickets() : Promise.resolve(),
  ]);
  await supportStore.ensureActiveSession("/support");
  await syncFromQuery();
  scrollToBottom();
});

watch(() => route.query, syncFromQuery);
watch(
  () => [
    supportStore.activeSession?.messages.length,
    supportStore.streamingText.length,
    supportStore.streamingSteps.length,
  ],
  () => scrollToBottom(),
);
</script>

<template>
  <section class="support-page">
    <header class="support-page-head">
      <div>
        <h1>客服与售后中心</h1>
        <p>
          可直接咨询商品或凭单号查询定制进度。登录后可查看我的定制需求和售后工单。
        </p>
      </div>
      <div class="support-tabs" role="tablist" aria-label="客服中心模块">
        <button
          type="button"
          class="support-tab"
          :class="{ 'is-active': tab === 'chat' }"
          @click="switchTab('chat')"
        >
          会话记录 ({{ supportStore.sessions.length }})
        </button>
        <button
          type="button"
          class="support-tab"
          :class="{ 'is-active': tab === 'tickets' }"
          @click="switchTab('tickets')"
        >
          我的工单
          <template v-if="loggedIn">({{ supportStore.tickets.length }})</template>
        </button>
        <button
          type="button"
          class="support-tab"
          :class="{ 'is-active': tab === 'progress' }"
          @click="switchTab('progress')"
        >
          定制进度
        </button>
        <button
          type="button"
          class="support-tab"
          :class="{ 'is-active': tab === 'kb' }"
          @click="switchTab('kb')"
        >
          帮助与 FAQ
        </button>
      </div>
    </header>

    <!-- TAB 1: Chat & Session History -->
    <div v-if="tab === 'chat'" class="support-split">
      <aside class="support-panel">
        <div class="support-panel-head">
          <strong>历史会话</strong>
          <button
            type="button"
            class="support-ghost-btn"
            :disabled="supportStore.loadingSession"
            @click="supportStore.startNewSession('/support')"
          >
            + 新会话
          </button>
        </div>
        <div class="support-list">
          <div
            v-if="!supportStore.sessions.length && !supportStore.loadingSessions"
            class="support-empty"
          >
            暂无会话记录，点击右上角发起新咨询。
          </div>
          <button
            v-for="item in supportStore.sessions"
            :key="item.sessionNo"
            type="button"
            class="support-list-item"
            :class="{
              'is-active': supportStore.activeSession?.sessionNo === item.sessionNo,
            }"
            @click="supportStore.openSession(item.sessionNo)"
          >
            <div class="support-list-title">
              <span>{{ item.title }}</span>
              <span v-if="item.handoffRequested" class="support-badge is-ok">
                已转人工
              </span>
            </div>
            <div class="support-list-meta">
              <span>{{ item.messageCount }} 条消息</span>
              <span>{{ syncTime(item.updatedAt) }}</span>
            </div>
          </button>
        </div>
      </aside>

      <div class="support-panel">
        <div class="support-panel-head">
          <strong>{{ supportStore.activeSession?.title || "在线客服对话" }}</strong>
          <span class="support-badge is-ok">
            {{
              supportStore.status?.aiMode === "DEEPSEEK"
                ? `DeepSeek · ${supportStore.status.model}`
                : "智能助手（本地模式）"
            }}
          </span>
        </div>

        <div ref="chatListEl" class="support-messages" style="min-height: 420px; max-height: 540px">
          <template v-if="supportStore.activeSession">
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

        <form class="support-composer" @submit.prevent="sendChat">
          <input
            v-model="chatInput"
            type="text"
            maxlength="2000"
            placeholder="输入你的问题：查询商品、对比规格、提交代充/定制需求或转人工…"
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
            :disabled="!chatInput.trim()"
          >
            发送
          </button>
        </form>
      </div>
    </div>

    <!-- TAB 2: Tickets (Login required) -->
    <template v-else-if="tab === 'tickets'">
      <div v-if="!loggedIn" class="support-panel">
        <div class="support-empty">
          <strong>提交工单与查看历史工单需先登录账号</strong>
          <p style="margin: 0; max-width: 420px">
            游客可免费使用智能客服咨询；登录后提交代充/定制需求单与售后工单，可获得专属单号并实时追踪处理进度。
          </p>
          <RouterLink
            class="support-primary-btn"
            :to="{ name: 'login', query: { redirect: '/support?tab=tickets' } }"
          >
            立即登录账号
          </RouterLink>
        </div>
      </div>

      <div v-else class="support-split">
        <aside class="support-panel">
          <div class="support-panel-head">
            <strong>工单列表</strong>
            <button
              type="button"
              class="support-primary-btn"
              @click="
                creatingTicket = true;
                supportStore.activeTicket = null;
              "
            >
              + 新建工单
            </button>
          </div>
          <div class="support-list">
            <div
              v-if="!supportStore.tickets.length && !supportStore.loadingTickets"
              class="support-empty"
            >
              暂无工单记录，点击右上角提交代充/定制需求或售后问题。
            </div>
            <button
              v-for="item in supportStore.tickets"
              :key="item.ticketNo"
              type="button"
              class="support-list-item"
              :class="{
                'is-active':
                  !creatingTicket &&
                  supportStore.activeTicket?.ticketNo === item.ticketNo,
              }"
              @click="
                creatingTicket = false;
                supportStore.openTicket(item.ticketNo);
              "
            >
              <div class="support-list-title">
                <span>{{ item.subject }}</span>
                <span class="support-badge" :class="statusClass(item.status)">
                  {{ ticketStatusLabels[item.status] }}
                </span>
              </div>
              <div class="support-list-meta">
                <span>{{ item.ticketNo }} · {{ ticketTypeLabels[item.ticketType] }}</span>
                <span>{{ syncTime(item.updatedAt) }}</span>
              </div>
            </button>
          </div>
        </aside>

        <div class="support-panel">
          <!-- Create Ticket Form -->
          <template v-if="creatingTicket">
            <div class="support-panel-head">
              <strong>提交新工单 / 需求单</strong>
              <button
                type="button"
                class="support-ghost-btn"
                @click="creatingTicket = false"
              >
                取消
              </button>
            </div>
            <form class="support-form" @submit.prevent="submitTicket">
              <div class="support-form-grid">
                <label class="support-field">
                  <span>工单类型</span>
                  <select v-model="ticketForm.ticketType" required>
                    <option value="TOPUP_REQUEST">代充需求</option>
                    <option value="AFTER_SALES">售后问题</option>
                    <option value="CONSULTATION">购买咨询</option>
                  </select>
                </label>
                <label class="support-field">
                  <span>标题</span>
                  <input
                    v-model="ticketForm.subject"
                    maxlength="160"
                    placeholder="如：ChatGPT Plus 月付代充 / 账号异常处理"
                    required
                  />
                </label>
              </div>

              <div class="support-form-grid">
                <label class="support-field">
                  <span>关联商品 Slug（可选）</span>
                  <input
                    v-model="ticketForm.productSlug"
                    maxlength="120"
                    placeholder="如：chatgpt-plus"
                  />
                </label>
                <label class="support-field">
                  <span>目标规格（可选）</span>
                  <input
                    v-model="ticketForm.skuName"
                    maxlength="100"
                    placeholder="如：月付标准版"
                  />
                </label>
              </div>

              <div class="support-form-grid">
                <label class="support-field">
                  <span>首选联系方式</span>
                  <select v-model="ticketForm.contactChannel">
                    <option value="TELEGRAM">Telegram</option>
                    <option value="WECHAT">微信</option>
                    <option value="EMAIL">邮箱</option>
                    <option value="OTHER">其他</option>
                  </select>
                </label>
                <label class="support-field">
                  <span>联系账号（可选）</span>
                  <input
                    v-model="ticketForm.contactValue"
                    maxlength="120"
                    placeholder="如 @username 或微信号"
                  />
                </label>
              </div>

              <label class="support-field">
                <span>详细说明</span>
                <textarea
                  v-model="ticketForm.details"
                  rows="5"
                  maxlength="4000"
                  placeholder="请填写你的具体需求、规格偏好或售后问题现象（切勿在工单中直接填写账号密码）"
                  required
                ></textarea>
              </label>

              <div>
                <button
                  type="submit"
                  class="support-primary-btn"
                  :disabled="supportStore.submittingTicket"
                >
                  {{ supportStore.submittingTicket ? "提交中…" : "确认提交并生成单号" }}
                </button>
              </div>
            </form>
          </template>

          <!-- Ticket Detail -->
          <template v-else-if="supportStore.activeTicket">
            <div class="support-panel-head">
              <div>
                <strong>{{ supportStore.activeTicket.subject }}</strong>
                <div class="support-ticket-meta">
                  <span>单号：{{ supportStore.activeTicket.ticketNo }}</span>
                  <button
                    type="button"
                    class="support-ghost-btn"
                    style="padding: 2px 8px"
                    @click="
                      shop.copy(supportStore.activeTicket.ticketNo, '工单号')
                    "
                  >
                    复制单号
                  </button>
                </div>
              </div>
              <div class="support-drawer-actions">
                <span
                  class="support-badge"
                  :class="statusClass(supportStore.activeTicket.status)"
                >
                  {{ ticketStatusLabels[supportStore.activeTicket.status] }}
                </span>
                <button
                  v-if="supportStore.activeTicket.status !== 'CLOSED'"
                  type="button"
                  class="support-ghost-btn"
                  :disabled="supportStore.submittingTicket"
                  @click="
                    supportStore.closeTicket(supportStore.activeTicket.ticketNo)
                  "
                >
                  关闭工单
                </button>
              </div>
            </div>

            <div class="support-ticket-body">
              <div class="support-card">
                <div class="support-ticket-meta">
                  <span>类型：{{ ticketTypeLabels[supportStore.activeTicket.ticketType] }}</span>
                  <span v-if="supportStore.activeTicket.productTitle">
                    商品：{{ supportStore.activeTicket.productTitle }}
                  </span>
                  <span v-if="supportStore.activeTicket.skuName">
                    规格：{{ supportStore.activeTicket.skuName }}
                  </span>
                  <span v-if="supportStore.activeTicket.contactValue">
                    联系方式：{{ supportStore.activeTicket.contactChannel }} /
                    {{ supportStore.activeTicket.contactValue }}
                  </span>
                </div>
                <p style="margin: 6px 0 0; white-space: pre-wrap; font-size: 0.9rem">
                  {{ supportStore.activeTicket.details }}
                </p>
              </div>

              <div
                v-for="reply in supportStore.activeTicket.replies"
                :key="reply.id"
                class="support-reply-item"
                :class="{ 'is-admin': reply.authorRole === 'ADMIN' }"
              >
                <div class="support-card-row">
                  <strong>
                    {{
                      reply.authorRole === "ADMIN"
                        ? `管理员 · ${reply.authorName}`
                        : reply.authorRole === "SYSTEM"
                          ? "系统通知"
                          : reply.authorName
                    }}
                  </strong>
                  <span class="support-msg-time">{{
                    syncTime(reply.createdAt)
                  }}</span>
                </div>
                <div style="white-space: pre-wrap; font-size: 0.88rem">
                  {{ reply.content }}
                </div>
              </div>
            </div>

            <form
              v-if="supportStore.activeTicket.status !== 'CLOSED'"
              class="support-composer"
              @submit.prevent="sendTicketReply"
            >
              <input
                v-model="replyInput"
                type="text"
                maxlength="4000"
                placeholder="补充说明或回复管理员…"
                :disabled="supportStore.submittingTicket"
              />
              <button
                type="submit"
                class="support-primary-btn"
                :disabled="supportStore.submittingTicket || !replyInput.trim()"
              >
                发送回复
              </button>
            </form>
          </template>

          <div v-else class="support-empty">
            选择左侧工单查看详情，或点击「新建工单」提交需求。
          </div>
        </div>
      </div>
    </template>

    <ServiceRequestProgress v-else-if="tab === 'progress'" :request-no="requestNo" />

    <!-- KB & FAQ -->
    <template v-else>
      <form
        class="support-composer"
        style="border-radius: 14px; border: 1px solid var(--line)"
        @submit.prevent="supportStore.loadKb(kbQuery)"
      >
        <input
          v-model="kbQuery"
          type="text"
          placeholder="搜索常见问题、购买流程、代充与售后说明…"
        />
        <button type="submit" class="support-primary-btn">搜索</button>
      </form>

      <div class="support-kb-grid">
        <article
          v-for="article in supportStore.kbArticles"
          :key="article.id"
          class="support-kb-card"
        >
          <div class="support-card-row">
            <span class="support-badge is-custom">
              {{ kbCategoryLabels[article.category] || article.category }}
            </span>
          </div>
          <h3>{{ article.title }}</h3>
          <p>{{ article.content }}</p>
        </article>
      </div>
    </template>
  </section>
</template>

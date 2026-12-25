import { defineStore } from "pinia";
import { ref } from "vue";
import {
  ApiError,
  message,
  support,
  type SupportCreateTicketInput,
  type SupportKbArticle,
  type SupportMessage,
  type SupportSessionDetail,
  type SupportSessionSummary,
  type SupportStatus,
  type SupportTicketDetail,
  type SupportTicketDraftCard,
  type SupportTicketStatus,
  type SupportTicketSummary,
  type SupportTicketType,
} from "@shop/api-client";
import { useShop } from "./shop";

const GUEST_TOKEN_KEY = "shop_support_guest_token";
const ACTIVE_SESSION_KEY = "shop_support_active_session";

function readStorage(key: string) {
  try {
    return window.localStorage.getItem(key) || "";
  } catch {
    return "";
  }
}

function writeStorage(key: string, value: string) {
  try {
    if (value) window.localStorage.setItem(key, value);
    else window.localStorage.removeItem(key);
  } catch {
    // ignore storage errors
  }
}

export const serviceRequestReceiptKey = "shop:service-request-receipt";

export const ticketTypeLabels: Record<SupportTicketType, string> = {
  AFTER_SALES: "售后问题",
  TOPUP_REQUEST: "代充需求",
  CUSTOM_REQUEST: "定制需求",
  CONSULTATION: "购买咨询",
};

export const ticketStatusLabels: Record<SupportTicketStatus, string> = {
  OPEN: "待处理",
  IN_PROGRESS: "处理中",
  WAITING_USER: "待你回复",
  RESOLVED: "已解决",
  CLOSED: "已关闭",
};

export const kbCategoryLabels: Record<string, string> = {
  FAQ: "常见问题",
  PURCHASE: "购买与付款",
  AFTER_SALES: "售后保障",
  CUSTOM: "代充与定制",
};

export const useSupport = defineStore("support", () => {
  const shop = useShop();

  const drawerOpen = ref(false);
  const status = ref<SupportStatus>();
  const guestToken = ref(readStorage(GUEST_TOKEN_KEY));
  const sessions = ref<SupportSessionSummary[]>([]);
  const activeSession = ref<SupportSessionDetail | null>(null);
  const sending = ref(false);
  const streamingText = ref("");
  const streamingSteps = ref<{ step: string; label: string; done: boolean }[]>([]);
  let activeAbort: AbortController | null = null;
  const loadingSessions = ref(false);
  const loadingSession = ref(false);

  const tickets = ref<SupportTicketSummary[]>([]);
  const activeTicket = ref<SupportTicketDetail | null>(null);
  const loadingTickets = ref(false);
  const loadingTicket = ref(false);
  const submittingTicket = ref(false);
  const pendingDraft = ref<SupportTicketDraftCard | null>(null);

  const kbArticles = ref<SupportKbArticle[]>([]);
  const loadingKb = ref(false);

  function setGuestToken(token: string) {
    guestToken.value = token;
    writeStorage(GUEST_TOKEN_KEY, token);
  }

  function setActiveSessionId(sessionNo: string) {
    writeStorage(ACTIVE_SESSION_KEY, sessionNo);
  }

  async function loadStatus() {
    try {
      status.value = await support.status();
    } catch {
      // ignore non-critical status fetch failure
    }
  }

  async function loadSessions() {
    loadingSessions.value = true;
    try {
      sessions.value = await support.listSessions(
        shop.user.username ? null : guestToken.value || null,
      );
    } catch (e) {
      shop.notify(message(e));
    } finally {
      loadingSessions.value = false;
    }
  }

  async function openSession(sessionNo: string) {
    loadingSession.value = true;
    try {
      const detail = await support.getSession(
        sessionNo,
        shop.user.username ? null : guestToken.value || null,
      );
      activeSession.value = detail;
      setActiveSessionId(detail.sessionNo);
    } catch {
      activeSession.value = null;
      setActiveSessionId("");
    } finally {
      loadingSession.value = false;
    }
  }

  async function startNewSession(sourcePath?: string) {
    loadingSession.value = true;
    try {
      const detail = await support.createSession(
        { sourcePath },
        shop.user.username ? null : guestToken.value || null,
      );
      if (detail.guestToken && !shop.user.username) {
        setGuestToken(detail.guestToken);
      }
      activeSession.value = detail;
      setActiveSessionId(detail.sessionNo);
      await loadSessions();
      return detail;
    } catch (e) {
      shop.notify(message(e));
      return null;
    } finally {
      loadingSession.value = false;
    }
  }

  async function ensureActiveSession(sourcePath?: string) {
    if (activeSession.value) return activeSession.value;
    const saved = readStorage(ACTIVE_SESSION_KEY);
    if (saved) {
      await openSession(saved);
      if (activeSession.value) return activeSession.value;
    }
    return startNewSession(sourcePath);
  }

  async function claimGuestSessionIfNeeded() {
    if (!shop.user.username || !guestToken.value) return;
    const target = activeSession.value?.sessionNo || readStorage(ACTIVE_SESSION_KEY);
    if (!target) return;
    try {
      await support.claimSession(target, guestToken.value);
      await loadSessions();
      await openSession(target);
    } catch {
      // Session may already be claimed or belong to another user; ignore silently
    }
  }

  function stopGenerating() {
    if (activeAbort) {
      activeAbort.abort();
      activeAbort = null;
    }
  }

  async function sendMessage(text: string, sourcePath?: string) {
    const trimmed = text.trim();
    if (!trimmed || sending.value) return;
    sending.value = true;
    streamingText.value = "";
    streamingSteps.value = [{ step: "connect", label: "正在连接智能客服…", done: false }];

    const controller = new AbortController();
    activeAbort = controller;

    try {
      const session = await ensureActiveSession(sourcePath);
      if (!session) return;

      const optimistic: SupportMessage = {
        id: -Date.now(),
        role: "USER",
        content: trimmed,
        metadata: {
          products: [],
          comparisons: [],
          ticketDraft: null,
          handoff: null,
          toolsUsed: [],
        },
        createdAt: new Date().toISOString(),
      };
      session.messages = [...session.messages, optimistic];

      const result = await support.sendMessageStream(
        session.sessionNo,
        { content: trimmed, sourcePath },
        shop.user.username ? null : guestToken.value || null,
        {
          signal: controller.signal,
          onStart(userMsg) {
            if (!activeSession.value || activeSession.value.sessionNo !== session.sessionNo) return;
            activeSession.value.messages = activeSession.value.messages.map((m) =>
              m.id === optimistic.id ? userMsg : m,
            );
          },
          onStatus(step, label) {
            const steps = streamingSteps.value.map((s) => ({ ...s, done: true }));
            const existingIdx = steps.findIndex((s) => s.step === step && s.label === label);
            if (existingIdx >= 0) {
              steps[existingIdx] = { step, label, done: false };
            } else {
              steps.push({ step, label, done: false });
            }
            streamingSteps.value = steps;
          },
          onDelta(chunk) {
            if (streamingSteps.value.some((s) => !s.done)) {
              streamingSteps.value = streamingSteps.value.map((s) => ({ ...s, done: true }));
            }
            streamingText.value += chunk;
          },
        },
      );

      if (result) {
        session.title = result.session.title;
        session.handoffRequested = result.session.handoffRequested;
        session.updatedAt = result.session.updatedAt;
        const filtered = session.messages.filter(
          (m) => m.id !== optimistic.id && m.id !== result.userMessage.id,
        );
        session.messages = [...filtered, result.userMessage, result.assistantMessage];

        const idx = sessions.value.findIndex(
          (s) => s.sessionNo === result.session.sessionNo,
        );
        if (idx >= 0) sessions.value.splice(idx, 1, result.session);
        else sessions.value.unshift(result.session);
      }
    } catch (e) {
      const isAbort = e instanceof DOMException && e.name === "AbortError";
      if (isAbort) {
        if (activeSession.value && streamingText.value.trim()) {
          activeSession.value.messages = [
            ...activeSession.value.messages,
            {
              id: -Date.now() - 1,
              role: "ASSISTANT",
              content: `${streamingText.value.trim()}\n\n（已停止生成）`,
              metadata: {
                products: [],
                comparisons: [],
                ticketDraft: null,
                handoff: null,
                toolsUsed: [],
              },
              createdAt: new Date().toISOString(),
            },
          ];
        }
      } else {
        if (activeSession.value) {
          activeSession.value.messages = activeSession.value.messages.filter(
            (m) => m.id > 0,
          );
        }
        shop.notify(message(e));
      }
    } finally {
      if (activeAbort === controller) activeAbort = null;
      sending.value = false;
      streamingText.value = "";
      streamingSteps.value = [];
    }
  }

  function openDrawer(sourcePath?: string) {
    drawerOpen.value = true;
    void loadStatus();
    void ensureActiveSession(sourcePath);
  }

  function closeDrawer() {
    drawerOpen.value = false;
  }

  async function loadKb(q = "") {
    loadingKb.value = true;
    try {
      kbArticles.value = await support.kb(q);
    } catch (e) {
      shop.notify(message(e));
    } finally {
      loadingKb.value = false;
    }
  }

  async function loadTickets(filterStatus?: SupportTicketStatus) {
    if (!shop.user.username) {
      tickets.value = [];
      activeTicket.value = null;
      return;
    }
    loadingTickets.value = true;
    try {
      tickets.value = await support.listTickets(filterStatus);
    } catch (e) {
      if (e instanceof ApiError && e.status === 401) {
        shop.clearSession();
        tickets.value = [];
      } else {
        shop.notify(message(e));
      }
    } finally {
      loadingTickets.value = false;
    }
  }

  async function openTicket(ticketNo: string) {
    loadingTicket.value = true;
    try {
      activeTicket.value = await support.getTicket(ticketNo);
    } catch (e) {
      shop.notify(message(e));
    } finally {
      loadingTicket.value = false;
    }
  }

  async function createTicket(input: SupportCreateTicketInput) {
    submittingTicket.value = true;
    try {
      const created = await support.createTicket({
        ...input,
        sessionNo: input.sessionNo ?? activeSession.value?.sessionNo ?? null,
      });
      activeTicket.value = created;
      pendingDraft.value = null;
      await loadTickets();
      shop.notify(`工单已提交，编号 ${created.ticketNo}`);
      return created;
    } catch (e) {
      shop.notify(message(e));
      return null;
    } finally {
      submittingTicket.value = false;
    }
  }

  async function replyTicket(ticketNo: string, content: string) {
    if (!content.trim()) return null;
    submittingTicket.value = true;
    try {
      const updated = await support.replyTicket(ticketNo, content.trim());
      activeTicket.value = updated;
      await loadTickets();
      shop.notify("回复已发送");
      return updated;
    } catch (e) {
      shop.notify(message(e));
      return null;
    } finally {
      submittingTicket.value = false;
    }
  }

  async function closeTicket(ticketNo: string) {
    submittingTicket.value = true;
    try {
      const updated = await support.closeTicket(ticketNo);
      activeTicket.value = updated;
      await loadTickets();
      shop.notify("工单已关闭");
      return updated;
    } catch (e) {
      shop.notify(message(e));
      return null;
    } finally {
      submittingTicket.value = false;
    }
  }

  return {
    drawerOpen,
    status,
    guestToken,
    sessions,
    activeSession,
    sending,
    streamingText,
    streamingSteps,
    loadingSessions,
    loadingSession,
    tickets,
    activeTicket,
    loadingTickets,
    loadingTicket,
    submittingTicket,
    pendingDraft,
    kbArticles,
    loadingKb,
    loadStatus,
    loadSessions,
    openSession,
    startNewSession,
    ensureActiveSession,
    claimGuestSessionIfNeeded,
    sendMessage,
    stopGenerating,
    openDrawer,
    closeDrawer,
    loadKb,
    loadTickets,
    openTicket,
    createTicket,
    replyTicket,
    closeTicket,
  };
});

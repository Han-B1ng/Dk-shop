import createClient from "openapi-fetch";
import type { paths, components, operations } from "./schema";

export type FulfillmentTag = "RECHARGE" | "ACCOUNT" | "CODE_VERIFY" | "CUSTOM";
export type CatalogSort = "priority" | "latest" | "price_asc" | "price_desc";

export interface CategoryItem {
  id: number;
  name: string;
  slug: string;
  sortOrder?: number;
  subtitle?: string | null;
}

export interface CategoryInputBody {
  name: string;
  slug: string;
  sortOrder?: number | null;
  subtitle?: string | null;
}

export interface SeriesVariantPreview {
  slug: string;
  title: string;
  variantLabel?: string | null;
  fulfillmentTag: FulfillmentTag;
  minPrice?: number | null;
  purchasable: boolean;
}

export interface SiblingProduct {
  id: number;
  slug: string;
  title: string;
  variantLabel?: string | null;
  fulfillmentTag: FulfillmentTag;
  minPrice?: number | null;
  purchasable: boolean;
}

export type Models = Omit<
  components["schemas"],
  "Category" | "CategoryInput" | "ProductView" | "ProductInput" | "Page" | "DashboardSummary"
> & {
  DashboardSummary: components["schemas"]["DashboardSummary"] & {
    todayPv: number;
    todayUv: number;
    monthRevenue: number;
    monthNetProfit: number;
  };
  Profile: { email?: string | null; emailAuthEnabled?: boolean };
  Category: CategoryItem;
  CategoryInput: CategoryInputBody;
  ProductView: components["schemas"]["ProductView"] & {
    sortOrder?: number;
    fulfillmentTag?: FulfillmentTag;
    groupKey?: string | null;
    groupTitle?: string | null;
    variantLabel?: string | null;
    taxonomyLocked?: boolean;
    seriesCount?: number;
    seriesMinPrice?: number | null;
    seriesMaxPrice?: number | null;
    seriesVariants?: SeriesVariantPreview[];
    siblings?: SiblingProduct[];
  };
  ProductInput: components["schemas"]["ProductInput"] & {
    sortOrder?: number;
    fulfillmentTag?: FulfillmentTag | null;
    groupKey?: string | null;
    groupTitle?: string | null;
    variantLabel?: string | null;
    taxonomyLocked?: boolean;
  };
  Page: {
    items: Models["ProductView"][];
    total: number;
    page: number;
    size: number;
  };
};
export type Product = Models["ProductView"];
export interface Shelf {
  category: CategoryItem;
  totalProducts: number;
  cardCount: number;
  items: Product[];
}
export interface ShelvesResponse {
  totalProducts: number;
  totalCards: number;
  shelves: Shelf[];
}
export type Query = Omit<
  NonNullable<operations["products"]["parameters"]["query"]>,
  "sort"
> & {
  sort?: CatalogSort;
  fulfillment?: FulfillmentTag;
  grouped?: boolean;
};
export const api = createClient<paths>({ credentials: "same-origin" });

export class ApiError extends Error {
  constructor(
    public status: number,
    message: string,
  ) {
    super(message);
  }
}
api.use({
  async onRequest({ request }) {
    if (request.method !== "GET") {
      const token = await read(api.GET("/api/v1/auth/csrf"));
      if (!token.token) throw Error("无法取得会话令牌");
      request.headers.set("X-CSRF-TOKEN", token.token);
    }
  },
  async onResponse({ response }) {
    if (!response.ok) {
      const problem = await response.json().catch(() => null);
      throw new ApiError(
        response.status,
        problem?.message || "服务暂不可用，请稍后重试",
      );
    }
  },
});
export async function read<T>(
  call: Promise<{ data?: T }>,
): Promise<NonNullable<T>> {
  const { data } = await call;
  if (data == null) throw Error("接口未返回数据");
  return data;
}
export async function login(body: Models["Login"]) {
  return read(api.POST("/api/v1/auth/login", { body }));
}
export const profile = (): Promise<Models["Profile"]> =>
  read(api.GET("/api/v1/auth/me"));
export const categories = (): Promise<CategoryItem[]> =>
  read(api.GET("/api/v1/categories")) as Promise<CategoryItem[]>;
export const config = () => read(api.GET("/api/v1/site/config"));
export const products = (query: Query): Promise<Models["Page"]> =>
  read(
    api.GET("/api/v1/products", {
      params: { query: query as NonNullable<operations["products"]["parameters"]["query"]> },
    }),
  ) as Promise<Models["Page"]>;
export const shelves = (
  params: { fulfillment?: FulfillmentTag; grouped?: boolean } = {},
): Promise<ShelvesResponse> => {
  const sp = new URLSearchParams();
  if (params.fulfillment) sp.set("fulfillment", params.fulfillment);
  if (params.grouped !== undefined) sp.set("grouped", String(params.grouped));
  const qs = sp.toString();
  return jsonRequest<ShelvesResponse>("/api/v1/products/shelves" + (qs ? `?${qs}` : ""));
};
export const message = (error: unknown) =>
  error instanceof Error ? error.message : "请求失败";

// Springdoc marks response record fields optional. The order API emits every
// field, including null content until delivery.
export type Order = Omit<Required<Models["Order"]>, "events" | "payments"> & {
  events: Required<Models["Event"]>[];
  payments: Required<Models["Payment"]>[];
};
export type OrderInput = Required<Models["Create"]>;
export type InventoryItem = Required<Models["Inventory"]>;
const params = (no: string) => ({ path: { no } });
const one = async (call: Promise<{ data?: Models["Order"] }>) =>
  (await read(call)) as Order;

export const orders = {
  async enabled() {
    try {
      return await read(
        api.GET("/api/v1/site/simulated-orders", { cache: "no-store" }),
      );
    } catch {
      return false;
    }
  },
  create: (body: OrderInput) => one(api.POST("/api/v1/orders", { body })),
  list: () => read(api.GET("/api/v1/orders")) as Promise<Order[]>,
  get: (no: string) =>
    one(api.GET("/api/v1/orders/{no}", { params: params(no) })),
  cancel: (no: string) =>
    one(api.POST("/api/v1/orders/{no}/cancel", { params: params(no) })),
  pay: (
    no: string,
    amount: number,
    scenario: NonNullable<Models["Pay"]["scenario"]>,
  ) =>
    one(
      api.POST("/api/v1/orders/{no}/pay", {
        params: params(no),
        body: { amount, scenario },
      }),
    ),
  downloadUrl: (no: string) =>
    "/api/v1/orders/" + encodeURIComponent(no) + "/download",
  adminList: () => read(api.GET("/api/v1/admin/orders")) as Promise<Order[]>,
  complete: (no: string, content: string) =>
    one(
      api.POST("/api/v1/admin/orders/{no}/complete", {
        params: params(no),
        body: { content },
      }),
    ),
  inventory: () =>
    read(api.GET("/api/v1/admin/inventory")) as Promise<InventoryItem[]>,
  async importCodes(body: Required<Models["AddCodes"]>) {
    await api.POST("/api/v1/admin/inventory", { body });
  },
};

export type AccountSession = Required<Models["Device"]>;

export const account = {
  async sendCode(email: string, purpose: Models["CodeRequest"]["purpose"]) {
    await api.POST("/api/v1/auth/code", { body: { email, purpose } });
  },
  async register(body: Models["Registration"]) {
    await api.POST("/api/v1/auth/register", { body });
  },
  async reset(body: Models["Reset"]) {
    await api.POST("/api/v1/auth/reset", { body });
  },
  async changePassword(body: Models["PasswordChange"]) {
    await api.POST("/api/v1/account/password", { body });
  },
  async sessions(): Promise<AccountSession[]> {
    return (await read(
      api.GET("/api/v1/account/sessions", { cache: "no-store" }),
    )) as AccountSession[];
  },
  async revoke(id: string) {
    await api.DELETE("/api/v1/account/sessions/{id}", {
      params: { path: { id } },
    });
  },
};

export type PricingSettings = Models["PricingSettings"];
export type PricingSettingsInput = Models["PricingSettingsInput"];
export type PricingSettingsUpdateResult = Models["PricingSettingsUpdateResult"];
export type ProductPricing = Models["ProductPricingView"];
export type SkuPricing = Models["SkuPricingView"];
export type ProductPricingInput = Models["ProductPricingInput"];
export type PriceRuleMode = Models["ProductPricingView"]["ruleMode"];
export type DefaultMarkupMode = Models["PricingSettings"]["defaultMode"];

export const pricing = {
  settings: () => read(api.GET("/api/v1/admin/pricing/settings")),
  updateSettings: (body: PricingSettingsInput) =>
    read(api.PUT("/api/v1/admin/pricing/settings", { body })),
  products: (q = "") =>
    read(api.GET("/api/v1/admin/pricing/products", { params: { query: { q } } })),
  product: (id: number) =>
    read(api.GET("/api/v1/admin/pricing/products/{id}", { params: { path: { id } } })),
  updateProduct: (id: number, body: ProductPricingInput) =>
    read(api.PUT("/api/v1/admin/pricing/products/{id}", { params: { path: { id } }, body })),
  resetProduct: (id: number) =>
    read(api.POST("/api/v1/admin/pricing/products/{id}/reset", { params: { path: { id } } })),
};

// ---- M5 Support Agent & Tickets ----

export type SupportTicketType =
  | "AFTER_SALES"
  | "TOPUP_REQUEST"
  | "CUSTOM_REQUEST"
  | "CONSULTATION";
export type SupportTicketStatus =
  | "OPEN"
  | "IN_PROGRESS"
  | "WAITING_USER"
  | "RESOLVED"
  | "CLOSED";
export type SupportTicketPriority = "LOW" | "NORMAL" | "HIGH";
export type SupportContactChannel = "TELEGRAM" | "WECHAT" | "EMAIL" | "OTHER";
export type SupportKbCategory = "FAQ" | "PURCHASE" | "AFTER_SALES" | "CUSTOM";

export interface SupportStatus {
  aiMode: "DEEPSEEK" | "MOCK";
  model: string;
  loggedIn: boolean;
}

export interface SupportProductCard {
  slug: string;
  title: string;
  summary: string;
  pricingType: string;
  deliveryType: string;
  deliveryNote: string | null;
  minPrice: number | null;
  skus: { name: string; price: number; stock: number }[];
}

export interface SupportSkuCompareRow {
  productSlug: string;
  productTitle: string;
  skuName: string;
  price: number | null;
  stock: number;
  deliveryType: string;
  deliveryNote: string | null;
}

export interface SupportTicketDraftCard {
  ticketType: SupportTicketType;
  subject: string;
  productSlug: string | null;
  productTitle: string | null;
  skuName: string | null;
  details: string;
  requiresLogin: boolean;
  createdTicketNo: string | null;
}

export interface SupportHandoffCard {
  telegram: string;
  wechat: string;
  email: string;
  homepage: string;
  referenceNo: string | null;
  suggestedText: string;
}

export interface SupportMessageMetadata {
  products: SupportProductCard[];
  comparisons: SupportSkuCompareRow[];
  ticketDraft: SupportTicketDraftCard | null;
  handoff: SupportHandoffCard | null;
  toolsUsed: string[];
}

export interface SupportMessage {
  id: number;
  role: "USER" | "ASSISTANT" | "SYSTEM";
  content: string;
  metadata: SupportMessageMetadata;
  createdAt: string;
}

export interface SupportSessionSummary {
  sessionNo: string;
  title: string;
  sourcePath: string | null;
  handoffRequested: boolean;
  messageCount: number;
  lastMessagePreview: string | null;
  createdAt: string;
  updatedAt: string;
}

export interface SupportSessionDetail {
  sessionNo: string;
  title: string;
  sourcePath: string | null;
  handoffRequested: boolean;
  guestToken: string | null;
  messages: SupportMessage[];
  createdAt: string;
  updatedAt: string;
}

export interface SupportSendMessageResult {
  session: SupportSessionSummary;
  userMessage: SupportMessage;
  assistantMessage: SupportMessage;
}

export interface SupportKbArticle {
  id: number;
  slug: string;
  title: string;
  category: SupportKbCategory;
  keywords: string;
  content: string;
  published: boolean;
  sortOrder: number;
  createdAt: string;
  updatedAt: string;
}

export interface SupportKbArticleInput {
  slug: string;
  title: string;
  category: SupportKbCategory;
  keywords: string;
  content: string;
  published: boolean;
  sortOrder: number;
}

export interface SupportTicketReply {
  id: number;
  authorRole: "USER" | "ADMIN" | "SYSTEM";
  authorName: string;
  content: string;
  createdAt: string;
}

export interface SupportTicketSummary {
  ticketNo: string;
  username: string;
  ticketType: SupportTicketType;
  status: SupportTicketStatus;
  priority: SupportTicketPriority;
  subject: string;
  productSlug: string | null;
  productTitle: string | null;
  skuName: string | null;
  replyCount: number;
  createdAt: string;
  updatedAt: string;
}

export interface SupportTicketDetail {
  ticketNo: string;
  username: string;
  ticketType: SupportTicketType;
  status: SupportTicketStatus;
  priority: SupportTicketPriority;
  subject: string;
  productSlug: string | null;
  productTitle: string | null;
  skuName: string | null;
  contactChannel: SupportContactChannel | null;
  contactValue: string | null;
  details: string;
  sessionNo: string | null;
  replies: SupportTicketReply[];
  createdAt: string;
  updatedAt: string;
}

export interface SupportCreateTicketInput {
  ticketType: SupportTicketType;
  subject: string;
  details: string;
  productSlug?: string | null;
  skuName?: string | null;
  contactChannel?: SupportContactChannel | null;
  contactValue?: string | null;
  sessionNo?: string | null;
}

export interface SupportToolUsageStat {
  tool: string;
  count: number;
}

export interface SupportTopQueryStat {
  query: string;
  count: number;
  lastAskedAt: string;
}

export interface SupportAnalyticsSummary {
  days: number;
  totalSessions: number;
  handoffSessions: number;
  handoffRate: number;
  userMessages: number;
  openTickets: number;
  totalRuns: number;
  deepSeekRuns: number;
  fallbackRuns: number;
  avgLatencyMs: number;
  totalPromptTokens: number;
  totalCompletionTokens: number;
  totalTokens: number;
  topTools: SupportToolUsageStat[];
  recentQueries: SupportTopQueryStat[];
}

export interface SupportStreamHandlers {
  signal?: AbortSignal;
  onStart?: (userMessage: SupportMessage) => void;
  onStatus?: (step: string, label: string) => void;
  onDelta?: (text: string) => void;
  onDone?: (result: SupportSendMessageResult) => void;
  onError?: (message: string) => void;
}

async function supportFetch<T>(
  path: string,
  options: {
    method?: string;
    body?: unknown;
    guestToken?: string | null;
  } = {},
): Promise<T> {
  const method = options.method || "GET";
  const headers: Record<string, string> = {};
  if (options.guestToken) {
    headers["X-Support-Guest-Token"] = options.guestToken;
  }
  if (method !== "GET") {
    const token = await read(api.GET("/api/v1/auth/csrf"));
    if (!token.token) throw Error("无法取得会话令牌");
    headers["X-CSRF-TOKEN"] = token.token;
    if (options.body !== undefined) {
      headers["Content-Type"] = "application/json";
    }
  }
  const response = await fetch(path, {
    method,
    credentials: "same-origin",
    headers,
    body: options.body !== undefined ? JSON.stringify(options.body) : undefined,
  });
  if (!response.ok) {
    const problem = await response.json().catch(() => null);
    throw new ApiError(
      response.status,
      problem?.message || "服务暂不可用，请稍后重试",
    );
  }
  if (response.status === 204) return undefined as T;
  return (await response.json()) as T;
}

function queryString(params: Record<string, string | undefined | null>) {
  const sp = new URLSearchParams();
  for (const [k, v] of Object.entries(params)) {
    if (v != null && v !== "") sp.set(k, v);
  }
  const s = sp.toString();
  return s ? `?${s}` : "";
}

export const support = {
  status: () => supportFetch<SupportStatus>("/api/v1/support/status"),
  kb: (q = "") =>
    supportFetch<SupportKbArticle[]>("/api/v1/support/kb" + queryString({ q })),
  createSession: (
    body: { title?: string; sourcePath?: string } = {},
    guestToken?: string | null,
  ) =>
    supportFetch<SupportSessionDetail>("/api/v1/support/sessions", {
      method: "POST",
      body,
      guestToken,
    }),
  listSessions: (guestToken?: string | null) =>
    supportFetch<SupportSessionSummary[]>("/api/v1/support/sessions", {
      guestToken,
    }),
  getSession: (sessionNo: string, guestToken?: string | null) =>
    supportFetch<SupportSessionDetail>(
      `/api/v1/support/sessions/${encodeURIComponent(sessionNo)}`,
      { guestToken },
    ),
  sendMessage: (
    sessionNo: string,
    body: { content: string; sourcePath?: string },
    guestToken?: string | null,
  ) =>
    supportFetch<SupportSendMessageResult>(
      `/api/v1/support/sessions/${encodeURIComponent(sessionNo)}/messages`,
      { method: "POST", body, guestToken },
    ),
  sendMessageStream: async (
    sessionNo: string,
    body: { content: string; sourcePath?: string },
    guestToken: string | null | undefined,
    handlers: SupportStreamHandlers,
  ): Promise<SupportSendMessageResult | null> => {
    const token = await read(api.GET("/api/v1/auth/csrf"));
    if (!token.token) throw Error("无法取得会话令牌");
    const headers: Record<string, string> = {
      "Content-Type": "application/json",
      Accept: "text/event-stream",
      "X-CSRF-TOKEN": token.token,
    };
    if (guestToken) {
      headers["X-Support-Guest-Token"] = guestToken;
    }

    const response = await fetch(
      `/api/v1/support/sessions/${encodeURIComponent(sessionNo)}/messages/stream`,
      {
        method: "POST",
        credentials: "same-origin",
        headers,
        body: JSON.stringify(body),
        signal: handlers.signal,
      },
    );
    if (!response.ok) {
      const problem = await response.json().catch(() => null);
      throw new ApiError(
        response.status,
        problem?.message || "服务暂不可用，请稍后重试",
      );
    }
    if (!response.body) {
      throw new ApiError(500, "浏览器不支持流式响应");
    }

    const reader = response.body.getReader();
    const decoder = new TextDecoder();
    let buffer = "";
    let finalResult: SupportSendMessageResult | null = null;
    let streamError: string | null = null;

    const dispatchBlock = (block: string) => {
      let eventName = "message";
      const dataLines: string[] = [];
      for (const rawLine of block.split(/\r?\n/)) {
        if (rawLine.startsWith("event:")) {
          eventName = rawLine.slice(6).trim();
        } else if (rawLine.startsWith("data:")) {
          dataLines.push(rawLine.slice(5).trim());
        }
      }
      if (!dataLines.length) return;
      const rawData = dataLines.join("\n");
      let parsed: unknown;
      try {
        parsed = JSON.parse(rawData);
      } catch {
        return;
      }
      if (eventName === "start") {
        const payload = parsed as { userMessage?: SupportMessage };
        if (payload.userMessage) handlers.onStart?.(payload.userMessage);
      } else if (eventName === "status") {
        const payload = parsed as { step?: string; label?: string };
        if (payload.label) handlers.onStatus?.(payload.step || "step", payload.label);
      } else if (eventName === "delta") {
        const payload = parsed as { text?: string };
        if (payload.text) handlers.onDelta?.(payload.text);
      } else if (eventName === "done") {
        finalResult = parsed as SupportSendMessageResult;
        handlers.onDone?.(finalResult);
      } else if (eventName === "error") {
        const payload = parsed as { message?: string };
        streamError = payload.message || "客服响应异常，请稍后重试";
        handlers.onError?.(streamError);
      }
    };

    while (true) {
      const { value, done } = await reader.read();
      if (done) break;
      buffer += decoder.decode(value, { stream: true });
      let idx = buffer.indexOf("\n\n");
      while (idx >= 0) {
        const block = buffer.slice(0, idx).trim();
        buffer = buffer.slice(idx + 2);
        if (block) dispatchBlock(block);
        idx = buffer.indexOf("\n\n");
      }
    }
    const tail = buffer.trim();
    if (tail) dispatchBlock(tail);

    if (streamError && !finalResult) {
      throw new ApiError(500, streamError);
    }
    return finalResult;
  },
  claimSession: (sessionNo: string, guestToken: string) =>
    supportFetch<SupportSessionSummary>(
      `/api/v1/support/sessions/${encodeURIComponent(sessionNo)}/claim`,
      { method: "POST", guestToken },
    ),
  listTickets: (status?: SupportTicketStatus) =>
    supportFetch<SupportTicketSummary[]>(
      "/api/v1/support/tickets" + queryString({ status }),
    ),
  createTicket: (body: SupportCreateTicketInput) =>
    supportFetch<SupportTicketDetail>("/api/v1/support/tickets", {
      method: "POST",
      body,
    }),
  getTicket: (ticketNo: string) =>
    supportFetch<SupportTicketDetail>(
      `/api/v1/support/tickets/${encodeURIComponent(ticketNo)}`,
    ),
  replyTicket: (ticketNo: string, content: string) =>
    supportFetch<SupportTicketDetail>(
      `/api/v1/support/tickets/${encodeURIComponent(ticketNo)}/replies`,
      { method: "POST", body: { content } },
    ),
  closeTicket: (ticketNo: string) =>
    supportFetch<SupportTicketDetail>(
      `/api/v1/support/tickets/${encodeURIComponent(ticketNo)}/close`,
      { method: "POST" },
    ),
  // Admin endpoints
  adminListTickets: (filters: {
    status?: SupportTicketStatus | "";
    type?: SupportTicketType | "";
    q?: string;
  } = {}) =>
    supportFetch<SupportTicketSummary[]>(
      "/api/v1/admin/support/tickets" +
        queryString({
          status: filters.status || undefined,
          type: filters.type || undefined,
          q: filters.q,
        }),
    ),
  adminGetTicket: (ticketNo: string) =>
    supportFetch<SupportTicketDetail>(
      `/api/v1/admin/support/tickets/${encodeURIComponent(ticketNo)}`,
    ),
  adminReplyTicket: (
    ticketNo: string,
    content: string,
    status?: SupportTicketStatus,
  ) =>
    supportFetch<SupportTicketDetail>(
      `/api/v1/admin/support/tickets/${encodeURIComponent(ticketNo)}/replies`,
      { method: "POST", body: { content, status } },
    ),
  adminUpdateTicketStatus: (
    ticketNo: string,
    status: SupportTicketStatus,
    priority?: SupportTicketPriority,
  ) =>
    supportFetch<SupportTicketDetail>(
      `/api/v1/admin/support/tickets/${encodeURIComponent(ticketNo)}/status`,
      { method: "PUT", body: { status, priority } },
    ),
  adminListKb: (q = "") =>
    supportFetch<SupportKbArticle[]>(
      "/api/v1/admin/support/kb" + queryString({ q }),
    ),
  adminCreateKb: (body: SupportKbArticleInput) =>
    supportFetch<SupportKbArticle>("/api/v1/admin/support/kb", {
      method: "POST",
      body,
    }),
  adminUpdateKb: (id: number, body: SupportKbArticleInput) =>
    supportFetch<SupportKbArticle>(`/api/v1/admin/support/kb/${id}`, {
      method: "PUT",
      body,
    }),
  adminDeleteKb: (id: number) =>
    supportFetch<void>(`/api/v1/admin/support/kb/${id}`, {
      method: "DELETE",
    }),
  adminAnalytics: (days = 7) =>
    supportFetch<SupportAnalyticsSummary>(
      `/api/v1/admin/support/analytics?days=${encodeURIComponent(String(days))}`,
    ),
};

// ---- M4-B Real Payment & Auto-Procurement ----

async function jsonRequest<T>(
  url: string,
  method: "GET" | "POST" | "PUT" | "DELETE" = "GET",
  body?: unknown,
): Promise<T> {
  const headers: Record<string, string> = { Accept: "application/json" };
  if (method !== "GET") {
    const token = await read(api.GET("/api/v1/auth/csrf"));
    if (!token.token) throw Error("无法取得会话令牌");
    headers["X-CSRF-TOKEN"] = token.token;
    if (body !== undefined) headers["Content-Type"] = "application/json";
  }
  const response = await fetch(url, {
    method,
    credentials: "same-origin",
    headers,
    body: body === undefined ? undefined : JSON.stringify(body),
  });
  if (!response.ok) {
    const problem = await response.json().catch(() => null);
    throw new ApiError(
      response.status,
      problem?.message || "服务暂不可用，请稍后重试",
    );
  }
  if (response.status === 204) return undefined as T;
  return (await response.json()) as T;
}

export type PaymentChannel = "ALIPAY" | "WECHAT" | "MANUAL_QR";
export type PaymentTxStatus = "PENDING" | "PAID" | "FAILED" | "CLOSED" | "REFUNDED";

export interface PaymentChannelStatus {
  channel: PaymentChannel;
  label: string;
  enabled: boolean;
  configured: boolean;
  manualConfirm: boolean;
}

export interface InitiatePaymentResponse {
  paymentNo: string;
  orderNo: string;
  channel: PaymentChannel;
  status: PaymentTxStatus;
  amount: number;
  payUrl: string | null;
  qrImageUrl: string | null;
  instructions: string | null;
  expiresAt: string;
}

export interface PaymentTransactionView {
  paymentNo: string;
  orderNo: string;
  channel: PaymentChannel;
  status: PaymentTxStatus;
  amount: number;
  providerTradeNo: string | null;
  confirmedBy: string | null;
  paidAt: string | null;
  createdAt: string;
}

export interface ManualConfirmRequest {
  paidAmount: number;
  referenceNo?: string;
  note?: string;
}

export const payments = {
  async channels(): Promise<PaymentChannelStatus[]> {
    try {
      return await jsonRequest<PaymentChannelStatus[]>("/api/v1/payments/channels");
    } catch {
      return [];
    }
  },
  initiate: (orderNo: string, channel: PaymentChannel) =>
    jsonRequest<InitiatePaymentResponse>(
      `/api/v1/orders/${encodeURIComponent(orderNo)}/payment`,
      "POST",
      { channel },
    ),
  adminList: () =>
    jsonRequest<PaymentTransactionView[]>("/api/v1/admin/payments"),
  adminConfirm: (paymentNo: string, body: ManualConfirmRequest) =>
    jsonRequest<PaymentTransactionView>(
      `/api/v1/admin/payments/${encodeURIComponent(paymentNo)}/confirm`,
      "POST",
      body,
    ),
};

export type ProcurementStatus =
  | "PENDING"
  | "QUOTED"
  | "CIRCUIT_BROKEN"
  | "SUBMITTED"
  | "UNKNOWN_TIMEOUT"
  | "DELIVERED"
  | "FAILED"
  | "MANUAL_FALLBACK";

export interface ProcurementConfigView {
  enabled: boolean;
  dryRun: boolean;
  merchantConfigured: boolean;
  defaultMinProfitAmount: number;
  maxQueryAttempts: number;
  queryRetryIntervalSeconds: number;
  whitelistedProductCount: number;
}

export interface SupplierProductPolicyView {
  productId: number;
  productSlug: string;
  rawName: string;
  externalId: string;
  remoteActive: boolean;
  autoProcureEnabled: boolean;
  minProfitAmount: number | null;
}

export interface UpdateProductPolicyInput {
  autoProcureEnabled: boolean;
  minProfitAmount: number | null;
}

export interface ProcurementOrderView {
  requestNo: string;
  orderNo: string;
  supplierCode: string;
  externalProductId: string;
  quantity: number;
  saleAmount: number;
  quotedCost: number | null;
  minProfitRequired: number | null;
  status: ProcurementStatus;
  supplierOrderNo: string | null;
  failureReason: string | null;
  queryAttempts: number;
  nextQueryAt: string | null;
  createdAt: string;
  updatedAt: string;
}

export const procurement = {
  config: () =>
    jsonRequest<ProcurementConfigView>("/api/v1/admin/procurement/config"),
  products: () =>
    jsonRequest<SupplierProductPolicyView[]>("/api/v1/admin/procurement/products"),
  updateProduct: (productId: number, body: UpdateProductPolicyInput) =>
    jsonRequest<SupplierProductPolicyView[]>(
      `/api/v1/admin/procurement/products/${productId}`,
      "PUT",
      body,
    ),
  orders: () =>
    jsonRequest<ProcurementOrderView[]>("/api/v1/admin/procurement/orders"),
  reconcile: (requestNo: string) =>
    jsonRequest<ProcurementOrderView>(
      `/api/v1/admin/procurement/orders/${encodeURIComponent(requestNo)}/query`,
      "POST",
    ),
};

// ---- #4 Privacy-Friendly Analytics ----

export interface DailyTrendPoint {
  date: string;
  pv: number;
  uv: number;
}

export interface SourceStat {
  source: string;
  pv: number;
  uv: number;
  ratio: number;
}

export interface TopProductStat {
  productSlug: string;
  productTitle: string;
  views: number;
  inquiryClicks: number;
}

export interface AnalyticsOverview {
  days: number;
  todayPv: number;
  todayUv: number;
  totalPv: number;
  totalUv: number;
  dailyTrend: DailyTrendPoint[];
  sources: SourceStat[];
  topProducts: TopProductStat[];
}

export const analytics = {
  overview: (days = 7) =>
    jsonRequest<AnalyticsOverview>(
      `/api/v1/admin/analytics/overview?days=${encodeURIComponent(String(days))}`,
    ),
};

// ---- #5 Manual Finance Ledger & Monthly Gross Margin ----

export type FinanceRecordType = "SALE_INCOME" | "REFUND" | "EXPENSE";
export type FinanceCategory =
  | "AI_GOODS"
  | "RECHARGE"
  | "CUSTOM_SERVICE"
  | "DIGITAL_SELF"
  | "OTHER";
export type FinancePaymentMethod = "WECHAT" | "ALIPAY" | "USDT" | "BANK" | "OTHER";

export interface FinanceRecordInput {
  recordDate: string;
  recordType: FinanceRecordType;
  category: FinanceCategory;
  title: string;
  productSlug?: string | null;
  customerContact?: string | null;
  revenueAmount: number;
  costAmount: number;
  feeAmount: number;
  paymentMethod: FinancePaymentMethod;
  note?: string | null;
}

export interface FinanceRecordView {
  id: number;
  recordNo: string;
  recordDate: string;
  recordType: FinanceRecordType;
  category: FinanceCategory;
  title: string;
  productSlug: string | null;
  customerContact: string | null;
  revenueAmount: number;
  costAmount: number;
  feeAmount: number;
  netProfit: number;
  paymentMethod: FinancePaymentMethod;
  note: string | null;
  createdAt: string;
  updatedAt: string;
}

export interface FinanceRecordPage {
  items: FinanceRecordView[];
  total: number;
  page: number;
  size: number;
}

export interface FinancePeriodTotals {
  orderCount: number;
  revenue: number;
  cost: number;
  fee: number;
  refund: number;
  expense: number;
  netProfit: number;
  marginRate: number;
}

export interface MonthlyFinanceRow {
  month: string;
  orderCount: number;
  revenue: number;
  cost: number;
  fee: number;
  refund: number;
  expense: number;
  netProfit: number;
  marginRate: number;
}

export interface CategoryFinanceRow {
  category: FinanceCategory;
  count: number;
  revenue: number;
  netProfit: number;
}

export interface FinanceSummary {
  currentMonth: FinancePeriodTotals;
  allTime: FinancePeriodTotals;
  monthlyReport: MonthlyFinanceRow[];
  byCategory: CategoryFinanceRow[];
}

export interface FinanceProductPreset {
  productId: number;
  slug: string;
  title: string;
  category: FinanceCategory;
  displayPrice: number | null;
  referenceCost: number | null;
}

export const finance = {
  summary: (months = 6) =>
    jsonRequest<FinanceSummary>(
      `/api/v1/admin/finance/summary?months=${encodeURIComponent(String(months))}`,
    ),
  records: (
    filters: {
      month?: string;
      type?: FinanceRecordType | "";
      category?: FinanceCategory | "";
      q?: string;
      page?: number;
      size?: number;
    } = {},
  ) =>
    jsonRequest<FinanceRecordPage>(
      "/api/v1/admin/finance/records" +
        queryString({
          month: filters.month || undefined,
          type: filters.type || undefined,
          category: filters.category || undefined,
          q: filters.q || undefined,
          page: filters.page ? String(filters.page) : undefined,
          size: filters.size ? String(filters.size) : undefined,
        }),
    ),
  create: (body: FinanceRecordInput) =>
    jsonRequest<FinanceRecordView>("/api/v1/admin/finance/records", "POST", body),
  update: (id: number, body: FinanceRecordInput) =>
    jsonRequest<FinanceRecordView>(`/api/v1/admin/finance/records/${id}`, "PUT", body),
  remove: (id: number) =>
    jsonRequest<void>(`/api/v1/admin/finance/records/${id}`, "DELETE"),
  productPresets: () =>
    jsonRequest<FinanceProductPreset[]>("/api/v1/admin/finance/product-presets"),
};

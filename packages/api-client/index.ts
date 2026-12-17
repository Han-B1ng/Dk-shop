import createClient from "openapi-fetch";
import type { paths, components, operations } from "./schema";

export type Models = components["schemas"] & {
  Profile: { email?: string | null; emailAuthEnabled?: boolean };
};
export type Product = Models["ProductView"];
export type Query = NonNullable<operations["products"]["parameters"]["query"]>;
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
export const categories = () => read(api.GET("/api/v1/categories"));
export const config = () => read(api.GET("/api/v1/site/config"));
export const products = (query: Query) =>
  read(api.GET("/api/v1/products", { params: { query } }));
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

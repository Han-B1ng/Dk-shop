import createClient from "openapi-fetch";
import type { paths, components, operations } from "./schema";

export type Models = components["schemas"];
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
      throw new ApiError(response.status, problem?.message || "服务暂不可用，请稍后重试");
    }
  },
});
export async function read<T>(call: Promise<{ data?: T }>): Promise<NonNullable<T>> {
  const { data } = await call;
  if (data == null) throw Error("接口未返回数据");
  return data;
}
export async function login(body: Models["Credentials"]) {
  return read(api.POST("/api/v1/auth/login", { body }));
}
export const profile = () => read(api.GET("/api/v1/auth/me"));
export const categories = () => read(api.GET("/api/v1/categories"));
export const config = () => read(api.GET("/api/v1/site/config"));
export const products = (query: Query) => read(api.GET("/api/v1/products", { params: { query } }));
export const message = (error: unknown) => (error instanceof Error ? error.message : "请求失败");

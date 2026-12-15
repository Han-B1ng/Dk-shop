import type { Order, Product } from "@shop/api-client";

export type CheckoutDraft = {
  slug: string;
  title: string;
  skuName: string;
  expectedPrice: number;
  deliveryType: Product["deliveryType"];
  fields: Record<string, string>;
  fieldLabels: Record<string, string>;
  contact: string;
  attempt?: { requestId: string; contact: string };
};

export function canPurchase(product: Product, sku: Product["skus"][number]) {
  return (
    product.status === "PUBLISHED" &&
    product.pricingType !== "CUSTOM" &&
    product.deliveryType !== "CONTACT" &&
    sku.stock > 0 &&
    product.purchasable
  );
}

export const testNotice =
  "仅使用测试数据，模拟支付不会产生真实扣款或真实发货。";

export const orderStatuses: Record<string, string> = {
  PENDING_PAYMENT: "待支付",
  PROCESSING: "处理中",
  COMPLETED: "已完成",
  CANCELLED: "已取消",
  CLOSED: "已关闭",
};

export const deliveryStatuses: Record<string, string> = {
  PENDING: "待交付",
  PROCESSING: "交付中",
  DELIVERED: "已交付",
  UNKNOWN: "交付结果待确认",
  MANUAL_REVIEW: "待人工核对",
  FAILED: "交付失败",
};

export function canPay(order: Order, now = Date.now()) {
  return (
    order.status === "PENDING_PAYMENT" &&
    order.paymentStatus === "UNPAID" &&
    Date.parse(order.expiresAt) > now
  );
}

export function orderStatus(order: Order, now = Date.now()) {
  if (order.status === "PENDING_PAYMENT" && Date.parse(order.expiresAt) <= now)
    return "CLOSED";
  return order.status;
}

export function yuan(amount: number) {
  return "¥" + Number(amount).toFixed(2);
}

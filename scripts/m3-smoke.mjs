// Run only against a disposable local database. Creates users, products and simulated orders.
import assert from "node:assert/strict";
import { randomUUID } from "node:crypto";

const port = process.env.SHOP_PORT;
assert(
  /^\d{1,5}$/.test(port) && process.env.M3_DISPOSABLE === "yes",
  "Set SHOP_PORT and M3_DISPOSABLE=yes for a disposable local instance",
);
assert(process.env.SHOP_ADMIN_PASSWORD, "Missing test admin password");
const base = "http://127.0.0.1:" + port + "/api/v1";
const tag = randomUUID().slice(0, 8);

function session() {
  let cookie = "";
  return async function request(path, body, expected) {
    const headers = {};
    if (body !== undefined) {
      headers["X-CSRF-TOKEN"] = (await request("/auth/csrf")).token;
      headers["Content-Type"] = "application/json";
    }
    headers.Cookie = cookie;
    const result = await fetch(base + path, {
      method: body === undefined ? "GET" : "POST",
      headers,
      redirect: "error",
      body: body == null ? undefined : JSON.stringify(body),
    });
    const set = result.headers.get("set-cookie");
    if (set) cookie = set.split(";")[0];
    const raw = await result.text();
    assert(
      expected ? expected.includes(result.status) : result.ok,
      path + " HTTP " + result.status,
    );
    return raw && result.headers.get("content-type")?.includes("json")
      ? JSON.parse(raw)
      : raw;
  };
}

const admin = session(),
  buyer = session(),
  other = session();
assert.equal(await session()("/site/simulated-orders"), true);
await admin("/auth/login", {
  username: "admin",
  password: process.env.SHOP_ADMIN_PASSWORD,
});
for (const [i, user] of [buyer, other].entries()) {
  const input = { username: "buyer" + i + tag, password: randomUUID() };
  await user("/auth/register", input);
  await user("/auth/login", input);
}
await buyer("/admin/orders", undefined, [403]);
const categoryId = (await admin("/categories"))[0].id;
for (const deliveryType of ["MANUAL", "DOWNLOAD", "API", "LICENSE_KEY"]) {
  const slug = "m3-" + deliveryType.toLowerCase().replace("_", "-") + "-" + tag;
  const skuName = "测试规格";
  await admin("/admin/products", {
    categoryId,
    slug,
    title: slug,
    summary: "模拟交易",
    description: "仅供测试",
    sourceType: deliveryType === "API" ? "SUPPLIER" : "SELF",
    pricingType: "FIXED",
    deliveryType,
    status: "PUBLISHED",
    skus: [{ name: skuName, price: 12.34, stock: 1 }],
    images: [],
  });
  if (deliveryType === "LICENSE_KEY") {
    await admin("/admin/inventory", { slug, skuName, codes: ["TEST-" + tag] });
  }
  const input = {
    slug,
    skuName,
    contact: "test@example.com",
    fields: {},
    expectedPrice: 12.34,
    requestId: randomUUID(),
  };
  const order = await buyer("/orders", input);
  const path = "/orders/" + order.orderNo;
  assert.equal((await buyer("/orders", input)).orderNo, order.orderNo);
  await other(path, undefined, [403, 404]);
  await other(
    path + "/pay",
    { amount: 12.34, scenario: "SUCCESS" },
    [403, 404],
  );
  assert.equal((await buyer(path + "/cancel", null)).status, "CANCELLED");
  const fresh = await buyer("/orders", { ...input, requestId: randomUUID() });
  const url = "/orders/" + fresh.orderNo;
  const payment = {
    amount: 12.34,
    scenario: deliveryType === "API" ? "TIMEOUT" : "SUCCESS",
  };
  const [paid, replay] = await Promise.all([
    buyer(url + "/pay", payment),
    buyer(url + "/pay", payment),
  ]);
  assert.equal(replay.paymentStatus, "PAID");
  assert.equal(replay.payments.length, 1);
  assert.equal(paid.paymentStatus, "PAID");
  await buyer(url + "/pay", payment);
  if (["MANUAL", "API"].includes(deliveryType)) {
    assert.equal(paid.status, "PROCESSING");
    if (deliveryType === "API") {
      assert.equal(paid.deliveryStatus, "UNKNOWN");
      await admin("/admin" + url + "/complete", { content: "过早提交" }, [409]);
      const deadline = Date.now() + 20000;
      while (
        (await buyer(url)).deliveryStatus === "UNKNOWN" &&
        Date.now() < deadline
      ) {
        await new Promise((resolve) => setTimeout(resolve, 500));
      }
      assert.equal((await buyer(url)).deliveryStatus, "MANUAL_REVIEW");
    }
    await admin("/admin" + url + "/complete", { content: "模拟人工核验完成" });
  }
  const final = await buyer(url);
  assert.equal(final.status, "COMPLETED");
  assert.equal(final.deliveryStatus, "DELIVERED");
  assert.equal(final.payments.length, 1);
  if (deliveryType === "DOWNLOAD") {
    assert((await buyer(url + "/download")).length);
    await other(url + "/download", undefined, [403, 404]);
  }
  if (deliveryType === "LICENSE_KEY")
    assert(final.content.includes("TEST-" + tag));
  console.log(deliveryType, "OK");
}
assert.equal((await buyer("/orders")).length, 8);
assert.equal((await other("/orders")).length, 0);
console.log("M3 HTTP smoke passed");

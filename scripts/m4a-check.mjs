// Read-only checks for a production-mode origin. No account, email or mutation required.
import assert from "node:assert/strict";

const target = new URL(process.argv[2] ?? "https://shop.hanb1ng.com");
const local = ["localhost", "127.0.0.1", "[::1]"].includes(target.hostname);
assert(local || target.protocol === "https:", "Public origins must use HTTPS");
assert(
  !target.username && !target.password,
  "Do not put credentials in the URL",
);
const apiOnly = process.argv.includes("--api-only");

async function check(path, allowed = [200]) {
  const response = await fetch(new URL(path, target.origin), {
    signal: AbortSignal.timeout(10000),
    redirect: "manual",
  });
  assert(allowed.includes(response.status), path + " HTTP " + response.status);
  return response;
}

assert.equal((await (await check("/api/v1/health")).text()).trim(), "OK");
assert.equal(
  await (await check("/api/v1/site/simulated-orders")).json(),
  false,
);
const profile = await (await check("/api/v1/auth/me")).json();
assert.equal(profile.emailAuthEnabled, true);
assert(!profile.admin && !profile.username && !profile.email);
const csrf = await check("/api/v1/auth/csrf");
assert((await csrf.json()).token);
const cookie = csrf.headers
  .getSetCookie()
  .find((c) => c.startsWith("SHOPSESSION="));
assert(
  cookie &&
    /;\s*HttpOnly/i.test(cookie) &&
    /;\s*Secure/i.test(cookie) &&
    /;\s*SameSite=(Lax|Strict)/i.test(cookie),
  "Check session cookie attributes",
);
for (const path of [
  "/api/v1/admin/products",
  "/api/v1/account/sessions",
  "/api/v1/orders",
]) {
  await check(path, [401, 403, 404]);
}
for (const path of ["/v3/api-docs", "/swagger-ui/index.html"]) {
  await check(path, [401, 403, 404]);
}
const config = await (await check("/api/v1/site/config")).json();
assert(
  !/本地示例|模拟交易/.test(config.announcement),
  "Replace the demo announcement",
);
const catalog = await (await check("/api/v1/products?size=100")).json();
assert(
  catalog.items.every(
    (p) =>
      !["sample-template", "mock-api"].includes(p.slug) &&
      !p.slug.startsWith("m3-"),
  ),
  "Demo products visible",
);
if (!apiOnly) {
  for (const path of ["/", "/products", "/services", "/admin/"]) {
    const html = await (await check(path)).text();
    assert(html.includes('id="app"'), path + " missing Vue mount");
    const src = html.match(/<script[^>]+src="([^"]+)"/)?.[1];
    assert(
      src && new URL(src, target).origin === target.origin,
      path + " missing local script",
    );
    assert(
      (await check(src)).headers.get("content-type")?.includes("javascript"),
    );
  }
}
console.log(
  "M4-A checks passed",
  target.origin,
  apiOnly ? "API only" : "API and web",
  catalog.total,
  "products",
);

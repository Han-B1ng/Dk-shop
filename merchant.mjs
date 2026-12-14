import { createHash } from "node:crypto";
const [op, code, num = "1"] = process.argv.slice(2);
const path = new Map([
  ["connect", "authentication/connect"],
  ["items", "commodity/items"],
  ["quote", "commodity/valuation"],
]).get(op);
const { MALL_APP_ID: app_id, MALL_APP_KEY: key } = process.env;
if (
  !path ||
  !app_id ||
  !key ||
  (op === "quote" && (!code || !/^\d*[1-9]\d*$/.test(num)))
)
  throw Error("检查 .env 和命令参数");
const form = new URLSearchParams(
  op === "quote" ? { app_id, code, num } : { app_id },
);
form.sort();
form.set(
  "sign",
  createHash("md5")
    .update([...form].map(([k, v]) => k + "=" + v).join("&") + "&key=" + key)
    .digest("hex"),
);
const res = await fetch("https://hongyuhub.com/shared/" + path, {
  method: "POST",
  body: form,
  redirect: "error",
  signal: AbortSignal.timeout(12000),
});
const result = await res.json();
if (!res.ok || Number(result.code) !== 200)
  throw Error(result.msg || "请求失败");
console.log(
  JSON.stringify(
    op === "items"
      ? result.data.flatMap((g) =>
          g.children.map(({ code, name, price }) => ({ code, name, price })),
        )
      : op === "connect"
        ? "连接成功"
        : result.data,
    null,
    2,
  ),
);

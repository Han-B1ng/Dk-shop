import { createServer } from "node:http";
import { readFileSync } from "node:fs";
const page = readFileSync(new URL("index.html", import.meta.url));
const picks = [46, 51, 513, 752];
let cache;
createServer(async (req, res) => {
  res.setHeader("X-Content-Type-Options", "nosniff");
  if (req.url === "/avatar.jpg")
    return res
      .writeHead(200, { "Content-Type": "image/jpeg" })
      .end(readFileSync(new URL("avatar.jpg", import.meta.url)));
  if (req.url === "/services") {
    try {
      const services = JSON.parse(
        readFileSync(new URL("services.json", import.meta.url)),
      );
      return res
        .writeHead(200, {
          "Content-Type": "application/json",
          "Cache-Control": "no-store",
        })
        .end(JSON.stringify(services));
    } catch {
      return res.writeHead(503).end();
    }
  }
  if (req.url === "/")
    return res
      .writeHead(200, { "Content-Type": "text/html;charset=utf-8" })
      .end(page);
  if (req.url != "/catalog") return res.writeHead(404).end();
  res.setHeader("Content-Type", "application/json");
  try {
    if (!cache || Date.now() - cache.time > 60000) {
      const r = await fetch(
        "https://hongyuhub.com/user/api/index/commodity?categoryId=0",
        { signal: AbortSignal.timeout(8000) },
      );
      const { code, data } = await r.json();
      if (!r.ok || code !== 200) throw Error();
      const items = picks
        .map((id) =>
          data.find(
            (x) =>
              x.id === id &&
              x.status === 1 &&
              !x.hide &&
              x.allow_distribution === 1 &&
              Number(x.price) > 0,
          ),
        )
        .filter(Boolean)
        .map(({ id, name, price }) => ({ id, name, price }));
      cache = { items, time: Date.now() };
    }
    res.end(JSON.stringify(cache));
  } catch {
    res.writeHead(503).end("{}");
  }
}).listen(4173, "127.0.0.1");

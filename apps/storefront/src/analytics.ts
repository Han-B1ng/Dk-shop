const SESSION_REF_KEY = "hb_session_ref_host";

function resolveReferrerHost(): string {
  try {
    const saved = sessionStorage.getItem(SESSION_REF_KEY);
    if (saved !== null) return saved;
    let host = "";
    if (document.referrer) {
      const parsed = new URL(document.referrer);
      if (parsed.hostname && parsed.hostname !== window.location.hostname) {
        host = parsed.hostname;
      }
    }
    sessionStorage.setItem(SESSION_REF_KEY, host);
    return host;
  } catch {
    return "";
  }
}

export function trackEvent(payload: {
  eventType: "PAGE_VIEW" | "PRODUCT_VIEW" | "INQUIRY_CLICK";
  route?: string;
  productSlug?: string;
  productTitle?: string;
}) {
  try {
    const body = JSON.stringify({
      ...payload,
      referrerHost: resolveReferrerHost(),
    });
    if (navigator.sendBeacon) {
      const ok = navigator.sendBeacon(
        "/api/v1/analytics/event",
        new Blob([body], { type: "application/json" }),
      );
      if (ok) return;
    }
    void fetch("/api/v1/analytics/event", {
      method: "POST",
      headers: { "Content-Type": "application/json" },
      body,
      keepalive: true,
    }).catch(() => {});
  } catch {
    // Silent failure: never block storefront interaction
  }
}

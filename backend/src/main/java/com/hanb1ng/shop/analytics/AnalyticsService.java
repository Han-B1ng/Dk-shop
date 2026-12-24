package com.hanb1ng.shop.analytics;

import static com.hanb1ng.shop.analytics.AnalyticsModels.*;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

@Service
public class AnalyticsService {

  private static final ZoneId ZONE = ZoneId.of("Asia/Shanghai");
  private static final int MAX_EVENTS_PER_MINUTE = 120;
  private static final long WINDOW_MS = 60_000L;
  private static final int MAX_TRACKED_IPS = 4096;

  private static final List<String> BOT_TOKENS = List.of(
    "bot",
    "spider",
    "crawler",
    "slurp",
    "curl",
    "wget",
    "python-requests",
    "python-urllib",
    "go-http-client",
    "java/",
    "headless",
    "lighthouse",
    "ahrefs",
    "semrush",
    "bytespider",
    "bingpreview",
    "facebookexternalhit",
    "twitterbot",
    "telegrambot",
    "whatsapp",
    "discordbot",
    "uptime",
    "monitor"
  );

  private final AnalyticsMapper db;
  private final String appSalt;
  private final ConcurrentHashMap<String, Deque<Long>> rateWindows = new ConcurrentHashMap<>();

  public AnalyticsService(
    AnalyticsMapper db,
    @Value("${shop.analytics.salt:${shop.auth.code-key:hanb1ng-shop-analytics-v1}}") String appSalt
  ) {
    this.db = db;
    this.appSalt = (appSalt == null || appSalt.isBlank()) ? "hanb1ng-shop-analytics-v1" : appSalt;
  }

  public void clearRateLimitForTests() {
    rateWindows.clear();
  }

  public void recordEvent(TrackEventInput input, String clientIp, String userAgent) {
    if (input == null || input.eventType() == null || input.eventType().isBlank()) return;
    if (isBotUserAgent(userAgent)) return;

    String ip = normalizeIp(clientIp);
    if (!allowRate(ip)) return;

    EventType type;
    try {
      type = EventType.valueOf(input.eventType().trim().toUpperCase(Locale.ROOT));
    } catch (IllegalArgumentException ignored) {
      return;
    }

    LocalDate today = LocalDate.now(ZONE);
    String sourceBucket = normalizeSource(input.referrerHost());
    String visitorHash = hashVisitor(today, ip, userAgent);

    switch (type) {
      case PAGE_VIEW -> {
        String routeKey = normalizeRoute(input.route());
        db.upsertDailyPage(today, routeKey, sourceBucket);
        db.insertDailyVisitor(today, visitorHash, sourceBucket);
      }
      case PRODUCT_VIEW -> {
        String slug = sanitizeSlug(input.productSlug());
        if (slug == null) return;
        String title = sanitizeTitle(input.productTitle(), slug);
        db.upsertDailyProduct(today, slug, title, 1, 0);
        db.insertDailyVisitor(today, visitorHash, sourceBucket);
      }
      case INQUIRY_CLICK -> {
        String slug = sanitizeSlug(input.productSlug());
        String title;
        if (slug == null) {
          slug = "_custom_service";
          title = sanitizeTitle(input.productTitle(), "定制服务咨询");
        } else {
          title = sanitizeTitle(input.productTitle(), slug);
        }
        db.upsertDailyProduct(today, slug, title, 0, 1);
        db.insertDailyVisitor(today, visitorHash, sourceBucket);
      }
    }
  }

  public long todayPv() {
    return db.sumPvOnDate(LocalDate.now(ZONE));
  }

  public long todayUv() {
    return db.countUvOnDate(LocalDate.now(ZONE));
  }

  public AnalyticsOverview overview(int requestedDays) {
    int days = requestedDays >= 15 ? 30 : 7;
    LocalDate today = LocalDate.now(ZONE);
    LocalDate from = today.minusDays(days - 1L);

    Map<LocalDate, Long> pvByDate = new HashMap<>();
    for (var row : db.dailyPvBetween(from, today)) {
      pvByDate.put(row.statDate(), row.cnt());
    }
    Map<LocalDate, Long> uvByDate = new HashMap<>();
    for (var row : db.dailyUvBetween(from, today)) {
      uvByDate.put(row.statDate(), row.cnt());
    }

    List<DailyTrendPoint> trend = new ArrayList<>(days);
    long totalPv = 0;
    long totalUv = 0;
    for (int i = 0; i < days; i++) {
      LocalDate d = from.plusDays(i);
      long pv = pvByDate.getOrDefault(d, 0L);
      long uv = uvByDate.getOrDefault(d, 0L);
      totalPv += pv;
      totalUv += uv;
      trend.add(new DailyTrendPoint(d, pv, uv));
    }

    long todayPv = pvByDate.getOrDefault(today, 0L);
    long todayUv = uvByDate.getOrDefault(today, 0L);

    Map<String, Long> sourcePv = new LinkedHashMap<>();
    for (var row : db.sourcePvBetween(from, today)) {
      sourcePv.put(row.sourceBucket(), row.cnt());
    }
    Map<String, Long> sourceUv = new LinkedHashMap<>();
    for (var row : db.sourceUvBetween(from, today)) {
      sourceUv.put(row.sourceBucket(), row.cnt());
    }

    Set<String> allSources = new LinkedHashSet<>();
    allSources.addAll(sourcePv.keySet());
    allSources.addAll(sourceUv.keySet());

    final long denomPv = totalPv;
    List<SourceStat> sources = allSources
      .stream()
      .map(src -> {
        long pv = sourcePv.getOrDefault(src, 0L);
        long uv = sourceUv.getOrDefault(src, 0L);
        BigDecimal ratio = denomPv > 0
          ? BigDecimal.valueOf(pv)
            .multiply(BigDecimal.valueOf(100))
            .divide(BigDecimal.valueOf(denomPv), 1, RoundingMode.HALF_UP)
          : BigDecimal.ZERO.setScale(1, RoundingMode.HALF_UP);
        return new SourceStat(src, pv, uv, ratio);
      })
      .sorted(Comparator.comparingLong(SourceStat::pv).reversed().thenComparing(SourceStat::source))
      .toList();

    List<TopProductStat> topProducts = db.topProductsBetween(from, today, 10);

    return new AnalyticsOverview(
      days,
      todayPv,
      todayUv,
      totalPv,
      totalUv,
      trend,
      sources,
      topProducts
    );
  }

  static boolean isBotUserAgent(String userAgent) {
    if (userAgent == null || userAgent.isBlank()) return true;
    String lower = userAgent.toLowerCase(Locale.ROOT);
    for (String token : BOT_TOKENS) {
      if (lower.contains(token)) return true;
    }
    return false;
  }

  static String normalizeRoute(String route) {
    if (route == null || route.isBlank()) return "other";
    String r = route.trim().toLowerCase(Locale.ROOT);
    if (r.equals("home") || r.equals("/")) return "home";
    if (r.equals("products") || r.equals("/products")) return "products";
    if (r.equals("detail") || r.startsWith("/products/")) return "detail";
    if (r.equals("services") || r.equals("/services")) return "services";
    if (r.equals("support") || r.equals("/support")) return "support";
    return "other";
  }

  static String normalizeSource(String referrerHost) {
    if (referrerHost == null || referrerHost.isBlank()) return "direct";
    String host = referrerHost.trim().toLowerCase(Locale.ROOT);
    int colon = host.indexOf(':');
    if (colon >= 0) host = host.substring(0, colon);
    if (
      host.isEmpty() ||
      host.equals("shop.hanb1ng.com") ||
      host.equals("localhost") ||
      host.equals("127.0.0.1")
    ) {
      return "direct";
    }
    if (host.equals("hanb1ng.com") || host.endsWith(".hanb1ng.com")) {
      return "hanb1ng.com";
    }
    if (
      host.contains("google.") ||
      host.contains("bing.") ||
      host.contains("baidu.") ||
      host.contains("duckduckgo.") ||
      host.contains("yahoo.") ||
      host.contains("sogou.") ||
      host.contains("so.com") ||
      host.contains("yandex.")
    ) {
      return "search";
    }
    if (
      host.equals("t.me") ||
      host.endsWith(".t.me") ||
      host.contains("telegram.") ||
      host.equals("x.com") ||
      host.contains("twitter.") ||
      host.contains("github.") ||
      host.contains("weibo.") ||
      host.contains("zhihu.") ||
      host.contains("v2ex.") ||
      host.contains("reddit.") ||
      host.contains("bilibili.") ||
      host.contains("xiaohongshu.") ||
      host.contains("douyin.") ||
      host.contains("weixin.") ||
      host.contains("wechat.") ||
      host.contains("discord.")
    ) {
      return "social";
    }
    return "other";
  }

  private String hashVisitor(LocalDate statDate, String clientIp, String userAgent) {
    String uaPrefix = userAgent == null ? "" : userAgent.substring(0, Math.min(userAgent.length(), 80));
    String raw = statDate + ":" + clientIp + ":" + uaPrefix + ":" + appSalt;
    try {
      MessageDigest md = MessageDigest.getInstance("SHA-256");
      byte[] digest = md.digest(raw.getBytes(StandardCharsets.UTF_8));
      StringBuilder sb = new StringBuilder(64);
      for (byte b : digest) {
        sb.append(String.format("%02x", b));
      }
      return sb.toString();
    } catch (NoSuchAlgorithmException e) {
      throw new IllegalStateException("SHA-256 unavailable", e);
    }
  }

  private boolean allowRate(String ip) {
    long now = System.currentTimeMillis();
    if (rateWindows.size() > MAX_TRACKED_IPS) {
      rateWindows.clear();
    }
    Deque<Long> q = rateWindows.computeIfAbsent(ip, k -> new ArrayDeque<>());
    synchronized (q) {
      while (!q.isEmpty() && now - q.peekFirst() > WINDOW_MS) {
        q.pollFirst();
      }
      if (q.size() >= MAX_EVENTS_PER_MINUTE) {
        return false;
      }
      q.addLast(now);
      return true;
    }
  }

  private static String normalizeIp(String ip) {
    if (ip == null || ip.isBlank()) return "unknown";
    int comma = ip.indexOf(',');
    String first = comma >= 0 ? ip.substring(0, comma) : ip;
    return first.trim();
  }

  private static String sanitizeSlug(String slug) {
    if (slug == null) return null;
    String s = slug.trim();
    if (s.isEmpty()) return null;
    return s.length() > 120 ? s.substring(0, 120) : s;
  }

  private static String sanitizeTitle(String title, String fallback) {
    String t = (title == null || title.isBlank()) ? fallback : title.trim();
    return t.length() > 160 ? t.substring(0, 160) : t;
  }
}

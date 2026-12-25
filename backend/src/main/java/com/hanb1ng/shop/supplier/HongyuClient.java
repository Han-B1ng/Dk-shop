package com.hanb1ng.shop.supplier;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.IOException;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.net.http.HttpTimeoutException;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Duration;
import java.time.Instant;
import java.util.*;
import java.util.concurrent.atomic.AtomicReference;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

@Component
public class HongyuClient {

  private static final Logger log = LoggerFactory.getLogger(HongyuClient.class);
  private static final Duration PUBLIC_TIMEOUT = Duration.ofSeconds(8);
  private static final Duration MERCHANT_TIMEOUT = Duration.ofSeconds(12);
  private static final Duration CACHE_TTL = Duration.ofSeconds(60);
  private static final int PUBLIC_CATALOG_MAX_ATTEMPTS = 2;

  public record RawWidget(
    String name,
    String title,
    String type,
    String placeholder,
    boolean required,
    List<String> options
  ) {}

  public record HongyuCommodity(
    String externalId,
    String name,
    BigDecimal price,
    String cover,
    String categoryName,
    List<String> tags,
    int deliveryWay,
    String stockText,
    boolean inStock,
    List<RawWidget> widgets
  ) {}

  public record HongyuOrderResult(
    String requestNo,
    String supplierOrderNo,
    String remoteStatus,
    boolean delivered,
    boolean failed,
    String deliveryContent,
    String message
  ) {}

  private record CacheEntry(List<HongyuCommodity> items, Instant fetchedAt) {}

  private final ObjectMapper json;
  private final SupplierMapper db;
  private final HttpClient http;
  private final String baseUrl;
  private final String appId;
  private final String appKey;
  private final long publicRetryBackoffMs;
  private final AtomicReference<CacheEntry> cache = new AtomicReference<>();

  @Autowired
  public HongyuClient(
    ObjectMapper json,
    SupplierMapper db,
    @Value("${shop.supplier.hongyu.base-url:https://hongyuhub.com}") String baseUrl,
    @Value("${shop.supplier.hongyu.app-id:}") String appId,
    @Value("${shop.supplier.hongyu.app-key:}") String appKey,
    @Value("${shop.supplier.hongyu.public-retry-backoff-ms:1500}") long publicRetryBackoffMs
  ) {
    this(
      json,
      db,
      HttpClient
        .newBuilder()
        .connectTimeout(PUBLIC_TIMEOUT)
        .followRedirects(HttpClient.Redirect.NEVER)
        .build(),
      baseUrl,
      appId,
      appKey,
      publicRetryBackoffMs
    );
  }

  HongyuClient(
    ObjectMapper json,
    SupplierMapper db,
    HttpClient http,
    String baseUrl,
    String appId,
    String appKey,
    long publicRetryBackoffMs
  ) {
    this.json = json;
    this.db = db;
    this.http = http;
    this.baseUrl = baseUrl.endsWith("/") ? baseUrl.substring(0, baseUrl.length() - 1) : baseUrl;
    this.appId = appId == null ? "" : appId.trim();
    this.appKey = appKey == null ? "" : appKey.trim();
    this.publicRetryBackoffMs = Math.max(0L, publicRetryBackoffMs);
  }

  public boolean isMerchantConfigured() {
    return !appId.isBlank() && !appKey.isBlank();
  }

  public String mode() {
    return isMerchantConfigured() ? "MERCHANT_API" : "PUBLIC_FEED";
  }

  public List<HongyuCommodity> fetchPublicCatalog(boolean forceRefresh) {
    var existing = cache.get();
    if (
      !forceRefresh &&
      existing != null &&
      Duration.between(existing.fetchedAt(), Instant.now()).compareTo(CACHE_TTL) < 0
    ) {
      return existing.items();
    }

    long started = System.nanoTime();
    Integer statusCode = null;
    var req = HttpRequest
      .newBuilder(URI.create(baseUrl + "/user/api/index/commodity?categoryId=0"))
      .timeout(PUBLIC_TIMEOUT)
      .header("Accept", "application/json")
      .GET()
      .build();

    for (int attempt = 1; attempt <= PUBLIC_CATALOG_MAX_ATTEMPTS; attempt++) {
      try {
        var res = http.send(req, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
        statusCode = res.statusCode();
        long durationMs = (System.nanoTime() - started) / 1_000_000L;

        if (statusCode < 200 || statusCode >= 300) {
          recordLog(
            "hongyu.public.catalog",
            statusCode,
            Map.of("ok", false, "attempts", attempt, "durationMs", durationMs)
          );
          throw new SupplierFetchException("远端公开目录响应异常: HTTP " + statusCode);
        }

        JsonNode root = json.readTree(res.body());
        int apiCode = root.path("code").asInt(-1);
        if (apiCode != 200) {
          recordLog(
            "hongyu.public.catalog",
            statusCode,
            Map.of("ok", false, "apiCode", apiCode, "attempts", attempt, "durationMs", durationMs)
          );
          throw new SupplierFetchException("远端公开目录业务状态异常: code=" + apiCode);
        }

        JsonNode data = root.path("data");
        int totalCount = data.isArray() ? data.size() : 0;
        List<HongyuCommodity> valid = parseValidCommodities(data);

        recordLog(
          "hongyu.public.catalog",
          statusCode,
          Map.of(
            "ok",
            true,
            "totalCount",
            totalCount,
            "validCount",
            valid.size(),
            "attempts",
            attempt,
            "durationMs",
            durationMs
          )
        );

        cache.set(new CacheEntry(List.copyOf(valid), Instant.now()));
        return valid;
      } catch (SupplierFetchException e) {
        throw e;
      } catch (InterruptedException e) {
        Thread.currentThread().interrupt();
        long durationMs = (System.nanoTime() - started) / 1_000_000L;
        recordLog(
          "hongyu.public.catalog",
          statusCode,
          Map.of("ok", false, "error", "InterruptedException", "attempts", attempt, "durationMs", durationMs)
        );
        throw new SupplierFetchException("拉取公开目录被中断", e);
      } catch (IOException e) {
        if (attempt < PUBLIC_CATALOG_MAX_ATTEMPTS) {
          log.warn(
            "Hongyu public catalog fetch transient error ({}), retrying once after {}ms",
            e.getClass().getSimpleName(),
            publicRetryBackoffMs
          );
          if (publicRetryBackoffMs > 0) {
            try {
              Thread.sleep(publicRetryBackoffMs);
            } catch (InterruptedException ie) {
              Thread.currentThread().interrupt();
              long durationMs = (System.nanoTime() - started) / 1_000_000L;
              recordLog(
                "hongyu.public.catalog",
                statusCode,
                Map.of("ok", false, "error", "InterruptedException", "attempts", attempt, "durationMs", durationMs)
              );
              throw new SupplierFetchException("拉取公开目录重试退避被中断", ie);
            }
          }
          continue;
        }
        long durationMs = (System.nanoTime() - started) / 1_000_000L;
        recordLog(
          "hongyu.public.catalog",
          statusCode,
          Map.of("ok", false, "error", e.getClass().getSimpleName(), "attempts", attempt, "durationMs", durationMs)
        );
        throw new SupplierFetchException("拉取公开目录失败: " + e.getClass().getSimpleName(), e);
      } catch (RuntimeException e) {
        long durationMs = (System.nanoTime() - started) / 1_000_000L;
        recordLog(
          "hongyu.public.catalog",
          statusCode,
          Map.of("ok", false, "error", e.getClass().getSimpleName(), "attempts", attempt, "durationMs", durationMs)
        );
        throw new SupplierFetchException("拉取公开目录失败: " + e.getClass().getSimpleName(), e);
      }
    }
    throw new SupplierFetchException("拉取公开目录失败");
  }

  public JsonNode connect() {
    return postMerchant("connect", "/shared/authentication/connect", Map.of());
  }

  public JsonNode merchantItems() {
    return postMerchant("items", "/shared/commodity/items", Map.of());
  }

  public JsonNode merchantItem(String code) {
    if (code == null || code.isBlank()) throw new IllegalArgumentException("商品编码不能为空");
    return postMerchant("item", "/shared/commodity/item", Map.of("code", code.trim()));
  }

  public JsonNode valuation(String code, int num) {
    if (code == null || code.isBlank() || num <= 0) {
      throw new IllegalArgumentException("商品编码和数量必须有效");
    }
    return postMerchant(
      "valuation",
      "/shared/commodity/valuation",
      Map.of("code", code.trim(), "num", Integer.toString(num))
    );
  }

  public BigDecimal quoteTotalCost(String code, int num) {
    JsonNode data = valuation(code, num);
    BigDecimal cost = firstPrice(data, "amount", "total_price", "price", "money", "cost");
    if (cost == null || cost.signum() < 0) {
      throw new SupplierFetchException("鸿宇询价返回缺少有效价格字段");
    }
    return cost.setScale(2, RoundingMode.HALF_UP);
  }

  public HongyuOrderResult createOrder(
    String requestNo,
    String code,
    int num,
    String contact,
    Map<String, String> extraFields
  ) {
    if (requestNo == null || !requestNo.matches("^[0-9]{18}$")) {
      throw new IllegalArgumentException("request_no 必须为 18 位数字");
    }
    if (code == null || code.isBlank() || num <= 0) {
      throw new IllegalArgumentException("商品编码和数量必须有效");
    }
    Map<String, String> params = new TreeMap<>();
    params.put("request_no", requestNo);
    params.put("code", code.trim());
    params.put("num", Integer.toString(num));
    if (contact != null && !contact.isBlank()) {
      params.put("contact", contact.trim());
    }
    if (extraFields != null) {
      for (var entry : extraFields.entrySet()) {
        if (entry.getKey() != null && !entry.getKey().isBlank() && entry.getValue() != null) {
          params.putIfAbsent(entry.getKey(), entry.getValue());
        }
      }
    }
    JsonNode data = postMerchant("order.create", "/shared/order/create", params);
    return parseOrderResult(requestNo, data);
  }

  public HongyuOrderResult queryOrder(String requestNo) {
    if (requestNo == null || !requestNo.matches("^[0-9]{18}$")) {
      throw new IllegalArgumentException("request_no 必须为 18 位数字");
    }
    JsonNode data = postMerchant("order.query", "/shared/order/query", Map.of("request_no", requestNo));
    return parseOrderResult(requestNo, data);
  }

  private HongyuOrderResult parseOrderResult(String requestNo, JsonNode data) {
    String supplierOrderNo = firstText(data, "trade_no", "order_no", "id");
    String remoteStatus = firstText(data, "status", "delivery_status", "state");
    String deliveryContent = firstText(data, "secret", "card", "cards", "content", "delivery_content");
    String msg = firstText(data, "msg", "message");

    String upper = remoteStatus == null ? "" : remoteStatus.trim().toUpperCase(Locale.ROOT);
    boolean delivered = "1".equals(upper)
      || "SUCCESS".equals(upper)
      || "COMPLETED".equals(upper)
      || "DELIVERED".equals(upper)
      || (deliveryContent != null && !deliveryContent.isBlank());
    boolean failed = "FAILED".equals(upper)
      || "CLOSED".equals(upper)
      || "CANCELLED".equals(upper)
      || "REFUNDED".equals(upper)
      || "-1".equals(upper);

    return new HongyuOrderResult(requestNo, supplierOrderNo, remoteStatus, delivered, failed, deliveryContent, msg);
  }

  private BigDecimal firstPrice(JsonNode node, String... keys) {
    if (node == null || node.isNull() || node.isMissingNode()) return null;
    if (node.isNumber() || node.isTextual()) {
      return parsePrice(node);
    }
    for (String k : keys) {
      BigDecimal v = parsePrice(node.path(k));
      if (v != null) return v;
    }
    return null;
  }

  private static String firstText(JsonNode node, String... keys) {
    if (node == null || node.isNull() || node.isMissingNode()) return null;
    for (String k : keys) {
      JsonNode child = node.path(k);
      if (!child.isMissingNode() && !child.isNull()) {
        String text = child.isTextual() ? child.asText().trim() : child.toString();
        if (!text.isEmpty() && !"null".equals(text)) return text;
      }
    }
    return null;
  }

  private JsonNode postMerchant(String op, String path, Map<String, String> extraParams) {
    if (!isMerchantConfigured()) {
      throw new IllegalStateException("商户密钥未配置，当前运行在公开参考价模式");
    }
    Map<String, String> sorted = new TreeMap<>();
    sorted.put("app_id", appId);
    sorted.putAll(extraParams);
    String sign = signParams(sorted, appKey);

    StringBuilder form = new StringBuilder();
    for (var entry : sorted.entrySet()) {
      if (!form.isEmpty()) form.append('&');
      form
        .append(URLEncoder.encode(entry.getKey(), StandardCharsets.UTF_8))
        .append('=')
        .append(URLEncoder.encode(entry.getValue(), StandardCharsets.UTF_8));
    }
    form.append("&sign=").append(sign);

    long started = System.nanoTime();
    Integer statusCode = null;
    try {
      var req = HttpRequest
        .newBuilder(URI.create(baseUrl + path))
        .timeout(MERCHANT_TIMEOUT)
        .header("Content-Type", "application/x-www-form-urlencoded;charset=UTF-8")
        .header("Accept", "application/json")
        .POST(HttpRequest.BodyPublishers.ofString(form.toString(), StandardCharsets.UTF_8))
        .build();
      var res = http.send(req, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
      statusCode = res.statusCode();
      long durationMs = (System.nanoTime() - started) / 1_000_000L;

      if (statusCode < 200 || statusCode >= 300) {
        recordLog("hongyu.merchant." + op, statusCode, Map.of("ok", false, "durationMs", durationMs));
        throw new SupplierFetchException("商户只读接口响应异常: HTTP " + statusCode);
      }

      JsonNode root = json.readTree(res.body());
      int apiCode = root.path("code").asInt(-1);
      boolean ok = apiCode == 200;
      recordLog(
        "hongyu.merchant." + op,
        statusCode,
        Map.of("ok", ok, "apiCode", apiCode, "durationMs", durationMs)
      );
      if (!ok) {
        throw new SupplierFetchException("商户只读接口业务异常: code=" + apiCode);
      }
      return root.path("data");
    } catch (SupplierFetchException e) {
      throw e;
    } catch (InterruptedException e) {
      Thread.currentThread().interrupt();
      long durationMs = (System.nanoTime() - started) / 1_000_000L;
      recordLog(
        "hongyu.merchant." + op,
        statusCode,
        Map.of("ok", false, "error", "InterruptedException", "durationMs", durationMs)
      );
      throw new SupplierFetchException("商户接口请求被中断", e);
    } catch (HttpTimeoutException e) {
      long durationMs = (System.nanoTime() - started) / 1_000_000L;
      recordLog(
        "hongyu.merchant." + op,
        statusCode,
        Map.of("ok", false, "error", "HttpTimeoutException", "durationMs", durationMs)
      );
      throw new SupplierTimeoutException("商户接口请求超时，状态未知，需先查单: " + op, e);
    } catch (IOException e) {
      long durationMs = (System.nanoTime() - started) / 1_000_000L;
      recordLog(
        "hongyu.merchant." + op,
        statusCode,
        Map.of("ok", false, "error", e.getClass().getSimpleName(), "durationMs", durationMs)
      );
      throw new SupplierTimeoutException("商户接口网络异常，状态未知，需先查单: " + e.getClass().getSimpleName(), e);
    } catch (RuntimeException e) {
      long durationMs = (System.nanoTime() - started) / 1_000_000L;
      recordLog(
        "hongyu.merchant." + op,
        statusCode,
        Map.of("ok", false, "error", e.getClass().getSimpleName(), "durationMs", durationMs)
      );
      throw new SupplierFetchException("商户接口请求失败: " + e.getClass().getSimpleName(), e);
    }
  }

  static String signParams(Map<String, String> params, String key) {
    Map<String, String> sorted = new TreeMap<>(params);
    StringBuilder payload = new StringBuilder();
    for (var entry : sorted.entrySet()) {
      if (!payload.isEmpty()) payload.append('&');
      payload.append(entry.getKey()).append('=').append(entry.getValue());
    }
    payload.append("&key=").append(key);
    try {
      MessageDigest md = MessageDigest.getInstance("MD5");
      byte[] digest = md.digest(payload.toString().getBytes(StandardCharsets.UTF_8));
      StringBuilder hex = new StringBuilder(digest.length * 2);
      for (byte b : digest) {
        hex.append(Character.forDigit((b >>> 4) & 0xF, 16));
        hex.append(Character.forDigit(b & 0xF, 16));
      }
      return hex.toString();
    } catch (NoSuchAlgorithmException e) {
      throw new IllegalStateException("MD5 unavailable", e);
    }
  }

  private List<HongyuCommodity> parseValidCommodities(JsonNode data) {
    if (data == null || !data.isArray()) return List.of();
    List<HongyuCommodity> result = new ArrayList<>();
    for (JsonNode item : data) {
      int status = item.path("status").asInt(0);
      boolean hidden = item.path("hide").asBoolean(false) || item.path("hide").asInt(0) != 0;
      int allowDist = item.path("allow_distribution").asInt(0);
      BigDecimal price = parsePrice(item.path("price"));
      String externalId = item.path("id").asText("").trim();
      String name = item.path("name").asText("").trim();
      if (
        externalId.isEmpty() ||
        name.isEmpty() ||
        status != 1 ||
        hidden ||
        allowDist != 1 ||
        price == null ||
        price.signum() <= 0
      ) {
        continue;
      }

      String cover = item.path("cover").asText(null);
      if (cover != null && (!cover.startsWith("https://") || cover.length() > 512)) {
        cover = null;
      }

      String categoryName = item.path("category").path("name").asText("").trim();
      List<String> tags = new ArrayList<>();
      JsonNode tagsNode = item.path("tags_list");
      if (tagsNode.isArray()) {
        for (JsonNode t : tagsNode) {
          String tag = t.asText("").trim();
          if (!tag.isEmpty()) tags.add(tag);
        }
      }
      int deliveryWay = item.path("delivery_way").asInt(0);
      String stockText = item.path("stock").asText("").trim();
      boolean inStock = item.path("stock_state").asInt(1) != 0 && !"已售罄".equals(stockText);
      List<RawWidget> widgets = parseWidgets(item.path("widget"));

      result.add(
        new HongyuCommodity(
          externalId,
          name,
          price,
          cover,
          categoryName,
          List.copyOf(tags),
          deliveryWay,
          stockText,
          inStock,
          widgets
        )
      );
    }
    return result;
  }

  private BigDecimal parsePrice(JsonNode node) {
    if (node == null || node.isNull() || node.isMissingNode()) return null;
    try {
      return new BigDecimal(node.asText().trim());
    } catch (NumberFormatException e) {
      return null;
    }
  }

  private List<RawWidget> parseWidgets(JsonNode widgetNode) {
    if (widgetNode == null || widgetNode.isNull() || widgetNode.isMissingNode()) return List.of();
    JsonNode arr = widgetNode;
    if (widgetNode.isTextual()) {
      String text = widgetNode.asText().trim();
      if (text.isEmpty() || text.equals("[]") || text.equals("null")) return List.of();
      try {
        arr = json.readTree(text);
      } catch (IOException e) {
        return List.of();
      }
    }
    if (!arr.isArray()) return List.of();
    List<RawWidget> list = new ArrayList<>();
    for (JsonNode w : arr) {
      String name = w.path("name").asText("").trim();
      String title = w.path("cn").asText(w.path("title").asText(w.path("label").asText(""))).trim();
      String type = w.path("type").asText("text").trim();
      String placeholder = w.path("placeholder").asText("").trim();
      boolean required = w.path("required").asBoolean(true);
      List<String> options = new ArrayList<>();
      JsonNode dict = w.path("dict");
      if (dict.isArray()) {
        for (JsonNode d : dict) {
          String v = d.isTextual() ? d.asText().trim() : d.path("name").asText(d.path("value").asText("")).trim();
          if (!v.isEmpty()) options.add(v);
        }
      }
      if (!name.isEmpty() || !title.isEmpty()) {
        list.add(new RawWidget(name, title, type, placeholder, required, List.copyOf(options)));
      }
    }
    return List.copyOf(list);
  }

  private void recordLog(String operation, Integer statusCode, Map<String, Object> details) {
    try {
      db.logApi(operation, statusCode, json.writeValueAsString(details));
    } catch (Exception e) {
      log.debug("Failed to record api_logs for {}: {}", operation, e.getMessage());
    }
  }

  public static class SupplierFetchException extends RuntimeException {

    public SupplierFetchException(String message) {
      super(message);
    }

    public SupplierFetchException(String message, Throwable cause) {
      super(message, cause);
    }
  }

  public static class SupplierTimeoutException extends SupplierFetchException {

    public SupplierTimeoutException(String message, Throwable cause) {
      super(message, cause);
    }
  }
}

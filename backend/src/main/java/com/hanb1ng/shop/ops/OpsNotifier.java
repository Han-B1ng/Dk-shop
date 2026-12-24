package com.hanb1ng.shop.ops;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.hanb1ng.shop.auth.EmailCodeDelivery;
import com.hanb1ng.shop.ops.OpsModels.InvertedProduct;
import com.hanb1ng.shop.ops.OpsModels.NotifyTestResult;
import jakarta.annotation.PreDestroy;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.time.Instant;
import java.util.*;
import java.util.concurrent.*;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;

@Service
public class OpsNotifier {

  private static final Logger log = LoggerFactory.getLogger(OpsNotifier.class);
  private static final int MAX_PER_MINUTE_PER_CATEGORY = 3;
  private static final Duration TEST_COOLDOWN = Duration.ofSeconds(60);
  private static final Duration INVERSION_DEDUP_WINDOW = Duration.ofHours(12);

  private final EmailCodeDelivery mail;
  private final String adminEmail;
  private final String webhookUrl;
  private final ObjectMapper json;
  private final HttpClient httpClient;
  private final ExecutorService executor;

  private final Map<String, Deque<Instant>> rateWindows = new ConcurrentHashMap<>();
  private volatile Instant lastTestSentAt = Instant.EPOCH;
  private volatile String lastInversionSignature = "";
  private volatile Instant lastInversionSentAt = Instant.EPOCH;

  public OpsNotifier(
    EmailCodeDelivery mail,
    @Value("${shop.auth.admin-email:}") String adminEmail,
    @Value("${shop.notify.webhook-url:}") String webhookUrl,
    ObjectMapper json
  ) {
    this.mail = mail;
    this.adminEmail = primaryAdminEmail(adminEmail);
    this.webhookUrl = webhookUrl == null ? "" : webhookUrl.strip();
    this.json = json;
    this.httpClient = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(5)).build();
    this.executor = Executors.newSingleThreadExecutor(r -> {
      Thread t = new Thread(r, "ops-notifier");
      t.setDaemon(true);
      return t;
    });
  }

  @PreDestroy
  void shutdown() {
    executor.shutdownNow();
  }

  public boolean emailConfigured() {
    return mail.isConfigured() && !adminEmail.isBlank();
  }

  public boolean webhookConfigured() {
    return webhookUrl.startsWith("http://") || webhookUrl.startsWith("https://");
  }

  public void notifyNewServiceRequest(
    String requestNo,
    String serviceTitle,
    String contactInfo,
    String detail
  ) {
    String summary = safe(detail);
    if (summary.codePointCount(0, summary.length()) > 200) {
      summary = summary.substring(0, summary.offsetByCodePoints(0, 200)) + "…";
    }
    String subject = "[Han_B1ng Shop] 新定制需求 #" + requestNo;
    String body =
      "收到新的站内定制需求单：\n" +
      "- 单号：" + requestNo + "\n" +
      "- 服务主题：" + safe(serviceTitle) + "\n" +
      "- 联系方式：" + safe(contactInfo) + "\n" +
      "- 需求简述：" + summary + "\n\n" +
      "请前往管理后台「定制需求」Tab 查看详情并回复。";
    dispatchAsync("SERVICE_REQUEST", subject, body);
  }

  public void notifyNewTicket(String ticketNo, String ticketType, String subjectText, String username) {
    String subject = "[Han_B1ng Shop] 新客服工单 #" + ticketNo;
    String body =
      "收到新的客服/售后工单：\n" +
      "- 工单号：" + ticketNo + "\n" +
      "- 类型：" + safe(ticketType) + "\n" +
      "- 提交用户：" + safe(username) + "\n" +
      "- 主题：" + safe(subjectText) + "\n\n" +
      "请前往管理后台「客服中心」跟进处理。";
    dispatchAsync("SUPPORT_TICKET", subject, body);
  }

  public void notifyHumanHandoff(UUID sessionNo, String title, String userMessagePreview) {
    String subject = "[Han_B1ng Shop] 访客请求人工客服接管";
    String body =
      "AI 客服会话已触发转人工提醒：\n" +
      "- 会话编号：" + sessionNo + "\n" +
      "- 会话标题：" + safe(title) + "\n" +
      "- 最近消息：" + safe(userMessagePreview) + "\n\n" +
      "请留意 Telegram / 微信私信或后台工单。";
    dispatchAsync("HUMAN_HANDOFF", subject, body);
  }

  public void notifyPriceInversion(List<InvertedProduct> inverted) {
    if (inverted == null || inverted.isEmpty()) return;
    String signature = inverted
      .stream()
      .map(p -> p.id() + ":" + p.basePrice() + ":" + p.displayPrice())
      .sorted()
      .reduce((a, b) -> a + "|" + b)
      .orElse("");
    Instant now = Instant.now();
    synchronized (this) {
      if (
        signature.equals(lastInversionSignature) &&
        lastInversionSentAt.plus(INVERSION_DEDUP_WINDOW).isAfter(now)
      ) {
        return;
      }
      lastInversionSignature = signature;
      lastInversionSentAt = now;
    }

    StringBuilder sb = new StringBuilder();
    sb.append("检测到 ").append(inverted.size()).append(" 款已上架商品出现上游参考成本高于当前售价：\n\n");
    for (InvertedProduct p : inverted) {
      sb
        .append("- ")
        .append(p.title())
        .append(" (")
        .append(p.slug())
        .append(")：上游参考成本 ¥")
        .append(p.basePrice())
        .append(" > 展示售价 ¥")
        .append(p.displayPrice())
        .append("\n");
    }
    sb.append("\n请前往管理后台「工作台 / 定价规则」核查并调整售价。");
    dispatchAsync("PRICE_INVERSION", "[Han_B1ng Shop] 价格倒挂预警（" + inverted.size() + " 款商品）", sb.toString());
  }

  public NotifyTestResult sendTestNotification() {
    Instant now = Instant.now();
    synchronized (this) {
      if (lastTestSentAt.plus(TEST_COOLDOWN).isAfter(now)) {
        throw new ResponseStatusException(HttpStatus.TOO_MANY_REQUESTS, "测试通知发送过于频繁，请 60 秒后再试");
      }
      lastTestSentAt = now;
    }
    boolean emailReady = emailConfigured();
    boolean webhookReady = webhookConfigured();
    boolean dispatched = false;
    if (emailReady || webhookReady) {
      dispatched = true;
      dispatchAsync(
        "TEST",
        "[Han_B1ng Shop] 运营通知链路测试",
        "这是一封来自 Han_B1ng Shop 管理后台的测试通知。\n触发时间：" + now + "\n如果你收到此消息，说明实时运营提醒链路正常。"
      );
    }
    return new NotifyTestResult(emailReady, webhookReady, dispatched, now);
  }

  private void dispatchAsync(String category, String subject, String body) {
    if (!emailConfigured() && !webhookConfigured()) {
      return;
    }
    if (!allowRate(category)) {
      log.info("运营通知触发频控冷却，跳过发送: category={}", category);
      return;
    }
    try {
      executor.submit(() -> {
        try {
          if (emailConfigured()) {
            mail.sendPlainText(adminEmail, subject, body);
          }
          if (webhookConfigured()) {
            sendWebhook(subject + "\n" + body);
          }
        } catch (Exception e) {
          log.warn("异步运营通知执行异常: category={}", category);
        }
      });
    } catch (RejectedExecutionException ignored) {
      // Shutting down
    }
  }

  private boolean allowRate(String category) {
    if ("TEST".equals(category)) return true;
    Instant now = Instant.now();
    Instant cutoff = now.minusSeconds(60);
    Deque<Instant> window = rateWindows.computeIfAbsent(category, k -> new ArrayDeque<>());
    synchronized (window) {
      while (!window.isEmpty() && window.peekFirst().isBefore(cutoff)) {
        window.pollFirst();
      }
      if (window.size() >= MAX_PER_MINUTE_PER_CATEGORY) {
        return false;
      }
      window.addLast(now);
      return true;
    }
  }

  private void sendWebhook(String text) {
    try {
      String payload = json.writeValueAsString(Map.of("text", text));
      HttpRequest req = HttpRequest.newBuilder(URI.create(webhookUrl))
        .timeout(Duration.ofSeconds(5))
        .header("Content-Type", "application/json; charset=UTF-8")
        .POST(HttpRequest.BodyPublishers.ofString(payload))
        .build();
      HttpResponse<Void> res = httpClient.send(req, HttpResponse.BodyHandlers.discarding());
      if (res.statusCode() >= 400) {
        log.warn("Webhook 运营通知返回状态码 {}", res.statusCode());
      }
    } catch (Exception e) {
      log.warn("Webhook 运营通知发送失败");
    }
  }

  static String primaryAdminEmail(String raw) {
    if (raw == null || raw.isBlank()) return "";
    for (String part : raw.split("[,;]")) {
      String trimmed = part.strip();
      if (!trimmed.isEmpty()) return trimmed.toLowerCase(Locale.ROOT);
    }
    return "";
  }

  private static String safe(String s) {
    return s == null || s.isBlank() ? "-" : s.trim();
  }
}

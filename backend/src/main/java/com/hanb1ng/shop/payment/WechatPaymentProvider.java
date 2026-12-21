package com.hanb1ng.shop.payment;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.hanb1ng.shop.payment.PaymentModels.*;
import java.io.IOException;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.time.Duration;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.web.server.ResponseStatusException;

@Component
public class WechatPaymentProvider implements PaymentProvider {

  private static final Duration TIMEOUT = Duration.ofSeconds(12);
  private static final long MAX_TIMESTAMP_SKEW_SECONDS = 300L;
  private static final String NATIVE_PAY_PATH = "/v3/pay/transactions/native";

  private final PaymentProperties properties;
  private final ObjectMapper json;
  private final HttpClient http;

  public WechatPaymentProvider(PaymentProperties properties, ObjectMapper json) {
    this.properties = properties;
    this.json = json;
    this.http = HttpClient.newBuilder().connectTimeout(TIMEOUT).build();
  }

  @Override
  public PaymentChannel channel() {
    return PaymentChannel.WECHAT;
  }

  @Override
  public String displayName() {
    return "微信支付";
  }

  @Override
  public boolean isEnabled() {
    return properties.isEnabled() && properties.getWechat().isEnabled();
  }

  @Override
  public boolean isConfigured() {
    return properties.getWechat().isConfigured();
  }

  @Override
  public boolean isManualConfirm() {
    return false;
  }

  @Override
  public ProviderCreateResult createPayment(PaymentCreateCommand command) {
    var cfg = properties.getWechat();
    if (!cfg.isConfigured()) {
      throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, "微信支付参数尚未配置");
    }
    try {
      int totalFen = command.amount().multiply(BigDecimal.valueOf(100)).setScale(0, RoundingMode.HALF_UP).intValueExact();
      Map<String, Object> bodyMap = new LinkedHashMap<>();
      bodyMap.put("appid", cfg.getAppId());
      bodyMap.put("mchid", cfg.getMchId());
      bodyMap.put("description", command.subject());
      bodyMap.put("out_trade_no", command.paymentNo());
      bodyMap.put("time_expire", DateTimeFormatter.ISO_OFFSET_DATE_TIME.format(
        OffsetDateTime.ofInstant(command.expiresAt(), ZoneOffset.ofHours(8))
      ));
      bodyMap.put("notify_url", command.notifyUrl());
      bodyMap.put("amount", Map.of("total", totalFen, "currency", "CNY"));

      String body = json.writeValueAsString(bodyMap);
      String timestamp = Long.toString(Instant.now().getEpochSecond());
      String nonce = UUID.randomUUID().toString().replace("-", "");
      String signMessage = "POST\n" + NATIVE_PAY_PATH + "\n" + timestamp + "\n" + nonce + "\n" + body + "\n";
      String signature = PaymentCrypto.signSha256WithRsa(signMessage, cfg.getPrivateKey());
      String authorization = String.format(
        "WECHATPAY2-SHA256-RSA2048 mchid=\"%s\",nonce_str=\"%s\",signature=\"%s\",timestamp=\"%s\",serial_no=\"%s\"",
        cfg.getMchId(), nonce, signature, timestamp, cfg.getMchSerialNo()
      );

      String baseUrl = cfg.getApiBaseUrl().endsWith("/")
        ? cfg.getApiBaseUrl().substring(0, cfg.getApiBaseUrl().length() - 1)
        : cfg.getApiBaseUrl();
      var req = HttpRequest.newBuilder(URI.create(baseUrl + NATIVE_PAY_PATH))
        .timeout(TIMEOUT)
        .header("Authorization", authorization)
        .header("Accept", "application/json")
        .header("Content-Type", "application/json;charset=UTF-8")
        .POST(HttpRequest.BodyPublishers.ofString(body, StandardCharsets.UTF_8))
        .build();

      var res = http.send(req, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
      if (res.statusCode() < 200 || res.statusCode() >= 300) {
        throw new ResponseStatusException(HttpStatus.BAD_GATEWAY, "微信支付下单失败: HTTP " + res.statusCode());
      }
      JsonNode root = json.readTree(res.body());
      String codeUrl = root.path("code_url").asText("");
      if (codeUrl.isBlank()) {
        throw new ResponseStatusException(HttpStatus.BAD_GATEWAY, "微信支付未返回二维码链接");
      }
      return new ProviderCreateResult(codeUrl, null, "请使用微信扫码完成付款");
    } catch (ResponseStatusException e) {
      throw e;
    } catch (InterruptedException e) {
      Thread.currentThread().interrupt();
      throw new ResponseStatusException(HttpStatus.BAD_GATEWAY, "微信支付下单被中断", e);
    } catch (GeneralSecurityException | IOException | ArithmeticException e) {
      throw new ResponseStatusException(HttpStatus.BAD_GATEWAY, "微信支付下单异常: " + e.getMessage(), e);
    }
  }

  @Override
  public CallbackVerification verifyCallback(CallbackPayload payload) {
    var cfg = properties.getWechat();
    if (!cfg.isConfigured()) {
      return CallbackVerification.invalid("微信支付配置缺失");
    }
    String rawBody = payload.rawBody();
    Map<String, String> headers = payload.headers();
    if (rawBody == null || rawBody.isBlank() || headers == null) {
      return CallbackVerification.invalid("回调请求体或请求头缺失");
    }

    String timestamp = headerIgnoreCase(headers, "Wechatpay-Timestamp");
    String nonce = headerIgnoreCase(headers, "Wechatpay-Nonce");
    String signature = headerIgnoreCase(headers, "Wechatpay-Signature");
    if (timestamp == null || nonce == null || signature == null) {
      return CallbackVerification.invalid("微信回调签名头缺失");
    }

    try {
      long ts = Long.parseLong(timestamp.trim());
      long skew = Math.abs(Instant.now().getEpochSecond() - ts);
      if (skew > MAX_TIMESTAMP_SKEW_SECONDS) {
        return CallbackVerification.invalid("微信回调时间戳已过期");
      }
    } catch (NumberFormatException e) {
      return CallbackVerification.invalid("微信回调时间戳非法");
    }

    String message = timestamp.trim() + "\n" + nonce.trim() + "\n" + rawBody + "\n";
    if (!PaymentCrypto.verifySha256WithRsa(message, signature, cfg.getPlatformPublicKey())) {
      return CallbackVerification.invalid("微信 APIv3 验签失败");
    }

    try {
      JsonNode envelope = json.readTree(rawBody);
      JsonNode resource = envelope.path("resource");
      String ciphertext = resource.path("ciphertext").asText("");
      String resNonce = resource.path("nonce").asText("");
      String aad = resource.path("associated_data").asText("");
      if (ciphertext.isBlank() || resNonce.isBlank()) {
        return CallbackVerification.invalid("微信加密回调字段缺失");
      }

      String decryptedJson = PaymentCrypto.decryptAesGcm(cfg.getApiV3Key(), resNonce, aad, ciphertext);
      JsonNode tx = json.readTree(decryptedJson);

      String mchid = tx.path("mchid").asText("");
      if (!cfg.getMchId().equals(mchid)) {
        return CallbackVerification.invalid("商户号不匹配");
      }
      String paymentNo = tx.path("out_trade_no").asText("");
      String tradeNo = tx.path("transaction_id").asText("");
      String tradeState = tx.path("trade_state").asText("");
      int totalFen = tx.path("amount").path("total").asInt(-1);
      if (paymentNo.isBlank() || tradeNo.isBlank() || totalFen < 0) {
        return CallbackVerification.invalid("解密后的交易字段缺失");
      }
      BigDecimal paidAmount = BigDecimal.valueOf(totalFen, 2);

      Map<String, Object> sanitized = new LinkedHashMap<>();
      sanitized.put("out_trade_no", paymentNo);
      sanitized.put("transaction_id", tradeNo);
      sanitized.put("trade_state", tradeState);
      sanitized.put("amount_fen", totalFen);
      sanitized.put("mchid", mchid);

      if ("SUCCESS".equals(tradeState)) {
        return CallbackVerification.success(paymentNo, tradeNo, paidAmount, sanitized);
      }
      return CallbackVerification.notPaid(paymentNo, tradeNo, paidAmount, tradeState, sanitized);
    } catch (GeneralSecurityException | IOException e) {
      return CallbackVerification.invalid("微信回调解密或解析失败: " + e.getMessage());
    }
  }

  @Override
  public String successAckBody() {
    return "{\"code\":\"SUCCESS\",\"message\":\"成功\"}";
  }

  @Override
  public MediaType ackMediaType() {
    return MediaType.APPLICATION_JSON;
  }

  private static String headerIgnoreCase(Map<String, String> headers, String name) {
    for (var entry : headers.entrySet()) {
      if (entry.getKey() != null && entry.getKey().equalsIgnoreCase(name)) {
        return entry.getValue();
      }
    }
    return null;
  }
}

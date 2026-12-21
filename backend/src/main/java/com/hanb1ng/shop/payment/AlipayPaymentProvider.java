package com.hanb1ng.shop.payment;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.hanb1ng.shop.payment.PaymentModels.*;
import java.io.IOException;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.TreeMap;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.web.server.ResponseStatusException;

@Component
public class AlipayPaymentProvider implements PaymentProvider {

  private static final DateTimeFormatter ALIPAY_TIME = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss")
    .withZone(ZoneId.of("Asia/Shanghai"));
  private static final Duration TIMEOUT = Duration.ofSeconds(12);

  private final PaymentProperties properties;
  private final ObjectMapper json;
  private final HttpClient http;

  public AlipayPaymentProvider(PaymentProperties properties, ObjectMapper json) {
    this.properties = properties;
    this.json = json;
    this.http = HttpClient.newBuilder().connectTimeout(TIMEOUT).build();
  }

  @Override
  public PaymentChannel channel() {
    return PaymentChannel.ALIPAY;
  }

  @Override
  public String displayName() {
    return "支付宝";
  }

  @Override
  public boolean isEnabled() {
    return properties.isEnabled() && properties.getAlipay().isEnabled();
  }

  @Override
  public boolean isConfigured() {
    return properties.getAlipay().isConfigured();
  }

  @Override
  public boolean isManualConfirm() {
    return false;
  }

  @Override
  public ProviderCreateResult createPayment(PaymentCreateCommand command) {
    var cfg = properties.getAlipay();
    if (!cfg.isConfigured()) {
      throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, "支付宝收款参数尚未配置");
    }
    try {
      Map<String, Object> biz = new LinkedHashMap<>();
      biz.put("out_trade_no", command.paymentNo());
      biz.put("total_amount", command.amount().setScale(2, RoundingMode.HALF_UP).toPlainString());
      biz.put("subject", command.subject());
      biz.put("time_expire", ALIPAY_TIME.format(command.expiresAt()));

      Map<String, String> params = new TreeMap<>();
      params.put("app_id", cfg.getAppId());
      params.put("method", "alipay.trade.precreate");
      params.put("format", "JSON");
      params.put("charset", "utf-8");
      params.put("sign_type", "RSA2");
      params.put("timestamp", ALIPAY_TIME.format(Instant.now()));
      params.put("version", "1.0");
      if (command.notifyUrl() != null && !command.notifyUrl().isBlank()) {
        params.put("notify_url", command.notifyUrl());
      }
      params.put("biz_content", json.writeValueAsString(biz));

      String signContent = buildSignContent(params);
      String sign = PaymentCrypto.signSha256WithRsa(signContent, cfg.getPrivateKey());
      params.put("sign", sign);

      StringBuilder form = new StringBuilder();
      for (var entry : params.entrySet()) {
        if (!form.isEmpty()) form.append('&');
        form
          .append(URLEncoder.encode(entry.getKey(), StandardCharsets.UTF_8))
          .append('=')
          .append(URLEncoder.encode(entry.getValue(), StandardCharsets.UTF_8));
      }

      var req = HttpRequest.newBuilder(URI.create(cfg.getGatewayUrl()))
        .timeout(TIMEOUT)
        .header("Content-Type", "application/x-www-form-urlencoded;charset=UTF-8")
        .POST(HttpRequest.BodyPublishers.ofString(form.toString(), StandardCharsets.UTF_8))
        .build();
      var res = http.send(req, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
      if (res.statusCode() < 200 || res.statusCode() >= 300) {
        throw new ResponseStatusException(HttpStatus.BAD_GATEWAY, "支付宝网关响应异常: HTTP " + res.statusCode());
      }
      JsonNode root = json.readTree(res.body());
      JsonNode resp = root.path("alipay_trade_precreate_response");
      String code = resp.path("code").asText("");
      if (!"10000".equals(code)) {
        String subMsg = resp.path("sub_msg").asText(resp.path("msg").asText("预下单失败"));
        throw new ResponseStatusException(HttpStatus.BAD_GATEWAY, "支付宝预下单失败: " + subMsg);
      }
      String qrCode = resp.path("qr_code").asText("");
      if (qrCode.isBlank()) {
        throw new ResponseStatusException(HttpStatus.BAD_GATEWAY, "支付宝未返回支付二维码链接");
      }
      return new ProviderCreateResult(qrCode, null, "请使用支付宝扫码完成付款");
    } catch (ResponseStatusException e) {
      throw e;
    } catch (InterruptedException e) {
      Thread.currentThread().interrupt();
      throw new ResponseStatusException(HttpStatus.BAD_GATEWAY, "支付宝预下单请求被中断", e);
    } catch (GeneralSecurityException | IOException e) {
      throw new ResponseStatusException(HttpStatus.BAD_GATEWAY, "支付宝预下单调用异常: " + e.getMessage(), e);
    }
  }

  @Override
  public CallbackVerification verifyCallback(CallbackPayload payload) {
    var cfg = properties.getAlipay();
    if (!cfg.isConfigured()) {
      return CallbackVerification.invalid("支付宝配置缺失");
    }
    Map<String, String> params = payload.formParams();
    if (params == null || params.isEmpty()) {
      return CallbackVerification.invalid("回调参数为空");
    }
    String sign = params.get("sign");
    String signType = params.getOrDefault("sign_type", "RSA2");
    if (!"RSA2".equalsIgnoreCase(signType) || sign == null || sign.isBlank()) {
      return CallbackVerification.invalid("签名类型或签名缺失");
    }

    Map<String, String> filtered = new TreeMap<>();
    for (var entry : params.entrySet()) {
      String k = entry.getKey();
      String v = entry.getValue();
      if (k == null || v == null || v.isEmpty()) continue;
      if ("sign".equals(k) || "sign_type".equals(k)) continue;
      filtered.put(k, v);
    }
    String content = buildSignContent(filtered);
    if (!PaymentCrypto.verifySha256WithRsa(content, sign, cfg.getAlipayPublicKey())) {
      return CallbackVerification.invalid("支付宝 RSA2 验签失败");
    }

    String appId = params.get("app_id");
    if (!cfg.getAppId().equals(appId)) {
      return CallbackVerification.invalid("app_id 不匹配");
    }

    String paymentNo = params.get("out_trade_no");
    String tradeNo = params.get("trade_no");
    String totalAmountStr = params.get("total_amount");
    String tradeStatus = params.get("trade_status");
    if (paymentNo == null || paymentNo.isBlank() || tradeNo == null || tradeNo.isBlank() || totalAmountStr == null) {
      return CallbackVerification.invalid("关键交易字段缺失");
    }

    BigDecimal paidAmount;
    try {
      paidAmount = new BigDecimal(totalAmountStr.trim()).setScale(2, RoundingMode.HALF_UP);
    } catch (NumberFormatException e) {
      return CallbackVerification.invalid("金额格式非法");
    }

    Map<String, Object> sanitized = new LinkedHashMap<>();
    sanitized.put("out_trade_no", paymentNo);
    sanitized.put("trade_no", tradeNo);
    sanitized.put("trade_status", tradeStatus);
    sanitized.put("total_amount", paidAmount.toPlainString());
    sanitized.put("app_id", appId);

    if ("TRADE_SUCCESS".equals(tradeStatus) || "TRADE_FINISHED".equals(tradeStatus)) {
      return CallbackVerification.success(paymentNo, tradeNo, paidAmount, sanitized);
    }
    return CallbackVerification.notPaid(paymentNo, tradeNo, paidAmount, tradeStatus, sanitized);
  }

  @Override
  public String successAckBody() {
    return "success";
  }

  @Override
  public MediaType ackMediaType() {
    return MediaType.TEXT_PLAIN;
  }

  static String buildSignContent(Map<String, String> sortedParams) {
    StringBuilder sb = new StringBuilder();
    for (var entry : sortedParams.entrySet()) {
      if (entry.getValue() == null || entry.getValue().isEmpty()) continue;
      if (!sb.isEmpty()) sb.append('&');
      sb.append(entry.getKey()).append('=').append(entry.getValue());
    }
    return sb.toString();
  }
}

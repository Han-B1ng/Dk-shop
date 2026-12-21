package com.hanb1ng.shop.payment;

import com.hanb1ng.shop.order.OrderModels.PaymentResult;
import com.hanb1ng.shop.order.OrderModels.PaymentStatus;
import com.hanb1ng.shop.order.OrderModels.Status;
import com.hanb1ng.shop.payment.PaymentModels.*;
import com.hanb1ng.shop.product.CatalogCache;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.*;
import java.util.concurrent.ThreadLocalRandom;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

@Service
public class PaymentService {

  private static final Logger log = LoggerFactory.getLogger(PaymentService.class);
  private static final DateTimeFormatter PAY_NO_TIME = DateTimeFormatter.ofPattern("yyyyMMddHHmmss")
    .withZone(ZoneOffset.UTC);

  private final PaymentProperties properties;
  private final Map<PaymentChannel, PaymentProvider> providers;
  private final PaymentStore store;
  private final CatalogCache cache;
  private final ObjectProvider<PaymentFulfillmentHook> fulfillmentHook;

  public PaymentService(
    PaymentProperties properties,
    List<PaymentProvider> providerList,
    PaymentStore store,
    CatalogCache cache,
    ObjectProvider<PaymentFulfillmentHook> fulfillmentHook
  ) {
    this.properties = properties;
    Map<PaymentChannel, PaymentProvider> map = new EnumMap<>(PaymentChannel.class);
    for (PaymentProvider p : providerList) {
      map.put(p.channel(), p);
    }
    this.providers = Map.copyOf(map);
    this.store = store;
    this.cache = cache;
    this.fulfillmentHook = fulfillmentHook;
  }

  public List<ChannelStatus> listChannels() {
    List<ChannelStatus> list = new ArrayList<>();
    for (PaymentChannel channel : PaymentChannel.values()) {
      PaymentProvider p = providers.get(channel);
      if (p == null) continue;
      list.add(new ChannelStatus(
        channel,
        p.displayName(),
        p.isEnabled(),
        p.isConfigured(),
        p.isManualConfirm()
      ));
    }
    return list;
  }

  @Transactional
  public InitiatePaymentResponse initiatePayment(String username, UUID orderNo, PaymentChannel channel) {
    if (!properties.isEnabled()) {
      throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, "在线收款尚未开启");
    }
    PaymentProvider provider = providers.get(channel);
    if (provider == null || !provider.isEnabled()) {
      throw new ResponseStatusException(HttpStatus.CONFLICT, "当前收款渠道未开启");
    }
    if (!provider.isConfigured()) {
      throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, provider.displayName() + "尚未完成商户配置");
    }

    var order = store.lockOwnedOrder(orderNo, username);
    if (order == null) {
      throw new ResponseStatusException(HttpStatus.NOT_FOUND, "订单不存在");
    }
    if (order.paymentStatus() == PaymentStatus.PAID) {
      throw new ResponseStatusException(HttpStatus.CONFLICT, "订单已完成支付");
    }
    if (order.status() != Status.PENDING_PAYMENT || !order.expiresAt().isAfter(Instant.now())) {
      throw new ResponseStatusException(HttpStatus.CONFLICT, "当前订单状态不可发起支付");
    }

    var existing = store.findPendingTx(orderNo, channel);
    if (existing != null) {
      var manual = channel == PaymentChannel.MANUAL_QR ? properties.getManualQr() : null;
      return new InitiatePaymentResponse(
        existing.paymentNo(),
        orderNo.toString(),
        channel,
        existing.status(),
        existing.amount(),
        existing.payUrl(),
        manual != null && !manual.getQrImageUrl().isBlank() ? manual.getQrImageUrl() : null,
        manual != null ? manual.getInstructions() + "（付款单号：" + existing.paymentNo() + "）" : "请扫码完成支付",
        order.expiresAt()
      );
    }

    String paymentNo = generatePaymentNo(channel);
    String subject = order.title() + " - " + order.skuName();
    if (subject.length() > 120) subject = subject.substring(0, 120);
    String notifyUrl = buildNotifyUrl(channel);

    ProviderCreateResult created = provider.createPayment(
      new PaymentCreateCommand(paymentNo, orderNo.toString(), subject, order.amount(), notifyUrl, order.expiresAt())
    );
    store.insertTx(paymentNo, orderNo, channel, order.amount(), created.payUrl());
    store.addOrderEvent(orderNo, "已创建" + provider.displayName() + "付款单：" + paymentNo);

    return new InitiatePaymentResponse(
      paymentNo,
      orderNo.toString(),
      channel,
      PaymentTxStatus.PENDING,
      order.amount(),
      created.payUrl(),
      created.qrImageUrl(),
      created.instructions(),
      order.expiresAt()
    );
  }

  @Transactional
  public ResponseEntity<String> handleWebhook(PaymentChannel channel, CallbackPayload payload) {
    PaymentProvider provider = providers.get(channel);
    if (provider == null || !provider.isEnabled()) {
      return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE).body("channel disabled");
    }

    CallbackVerification verified = provider.verifyCallback(payload);
    if (!verified.validSignature()) {
      log.warn("Rejected invalid {} payment webhook: {}", channel, verified.failureReason());
      safeLogApi("payment.notify." + channel.name().toLowerCase(Locale.ROOT), 401, Map.of(
        "ok", false,
        "reason", verified.failureReason() == null ? "invalid_signature" : verified.failureReason()
      ));
      return ResponseEntity.status(HttpStatus.UNAUTHORIZED).body("invalid signature");
    }

    if (!verified.paid()) {
      safeLogApi("payment.notify." + channel.name().toLowerCase(Locale.ROOT), 200, Map.of(
        "ok", true,
        "paid", false,
        "paymentNo", String.valueOf(verified.paymentNo()),
        "status", String.valueOf(verified.failureReason())
      ));
      return ResponseEntity.ok().contentType(provider.ackMediaType()).body(provider.successAckBody());
    }

    var tx = store.lockTxByPaymentNo(verified.paymentNo());
    if (tx == null) {
      safeLogApi("payment.notify." + channel.name().toLowerCase(Locale.ROOT), 404, Map.of(
        "ok", false,
        "reason", "tx_not_found",
        "paymentNo", verified.paymentNo()
      ));
      return ResponseEntity.status(HttpStatus.NOT_FOUND).body("payment not found");
    }

    if (tx.channel() != channel) {
      return ResponseEntity.status(HttpStatus.BAD_REQUEST).body("channel mismatch");
    }

    // Idempotent replay: already PAID
    if (tx.status() == PaymentTxStatus.PAID) {
      if (tx.providerTradeNo() != null && !tx.providerTradeNo().equals(verified.providerTradeNo())) {
        log.error("Conflicting providerTradeNo for paid tx {}: existing={} incoming={}",
          tx.paymentNo(), tx.providerTradeNo(), verified.providerTradeNo());
        return ResponseEntity.status(HttpStatus.CONFLICT).body("trade conflict");
      }
      return ResponseEntity.ok().contentType(provider.ackMediaType()).body(provider.successAckBody());
    }

    settlePayment(tx, verified.paidAmount(), verified.providerTradeNo(), verified.sanitizedData(), null);
    safeLogApi("payment.notify." + channel.name().toLowerCase(Locale.ROOT), 200, Map.of(
      "ok", true,
      "paid", true,
      "paymentNo", tx.paymentNo(),
      "tradeNo", verified.providerTradeNo()
    ));
    return ResponseEntity.ok().contentType(provider.ackMediaType()).body(provider.successAckBody());
  }

  @Transactional
  public PaymentTransactionView confirmManualPayment(String adminUsername, String paymentNo, ManualConfirmRequest input) {
    var tx = store.lockTxByPaymentNo(paymentNo);
    if (tx == null) {
      throw new ResponseStatusException(HttpStatus.NOT_FOUND, "付款单不存在");
    }
    if (tx.channel() != PaymentChannel.MANUAL_QR) {
      throw new ResponseStatusException(HttpStatus.CONFLICT, "仅人工核验收款码渠道允许管理员手动确认收款");
    }
    if (tx.status() == PaymentTxStatus.PAID) {
      return toView(tx);
    }
    if (tx.status() != PaymentTxStatus.PENDING) {
      throw new ResponseStatusException(HttpStatus.CONFLICT, "当前付款单状态不可确认");
    }
    if (input.paidAmount().compareTo(tx.amount()) != 0) {
      throw new ResponseStatusException(HttpStatus.CONFLICT, "实收金额与订单金额不符");
    }

    String ref = (input.referenceNo() == null || input.referenceNo().isBlank())
      ? "MANUAL-" + paymentNo
      : input.referenceNo().trim();
    Map<String, Object> meta = new LinkedHashMap<>();
    meta.put("confirmedBy", adminUsername);
    meta.put("referenceNo", ref);
    if (input.note() != null && !input.note().isBlank()) {
      meta.put("note", input.note().trim());
    }

    settlePayment(tx, input.paidAmount(), ref, meta, adminUsername);
    var updated = store.lockTxByPaymentNo(paymentNo);
    return toView(updated);
  }

  public List<PaymentTransactionView> listRecentTransactions() {
    return store.listRecent(100);
  }

  private void settlePayment(
    PaymentStore.TxRow tx,
    BigDecimal paidAmount,
    String providerTradeNo,
    Map<String, Object> notifyData,
    String confirmedBy
  ) {
    var order = store.lockOrder(tx.orderNo());
    if (order == null) {
      throw new ResponseStatusException(HttpStatus.NOT_FOUND, "关联订单不存在");
    }
    if (paidAmount.compareTo(order.amount()) != 0) {
      store.addOrderEvent(order.orderNo(), "支付金额异常拦截：实付 " + paidAmount + "，应付 " + order.amount());
      throw new ResponseStatusException(HttpStatus.CONFLICT, "支付金额与订单金额不符");
    }
    if (order.paymentStatus() == PaymentStatus.PAID) {
      // Order already paid by another transaction — idempotently ignore
      return;
    }
    if (order.status() != Status.PENDING_PAYMENT) {
      store.addOrderEvent(order.orderNo(), "收到延迟到账通知（订单已关闭/取消），需人工核实退款：" + providerTradeNo);
      throw new ResponseStatusException(HttpStatus.CONFLICT, "订单已非待支付状态，请人工核实处理");
    }

    Instant now = Instant.now();
    store.markTxPaid(tx.paymentNo(), providerTradeNo, notifyData, confirmedBy, now);
    store.closeOtherPendingTxs(order.orderNo(), tx.paymentNo());
    store.recordOrderPayment(order.orderNo(), paidAmount, PaymentResult.SUCCESS);
    if (order.reservedSkuId() != null) {
      store.consumeReservedStock(order.reservedSkuId());
    }
    store.markOrderPaid(order.orderNo(), tx.channel(), providerTradeNo, now);
    cache.evictAll();

    String msg = confirmedBy != null
      ? "管理员(" + confirmedBy + ")已人工确认收款，交易单号：" + providerTradeNo
      : tx.channel().name() + " 支付成功，交易单号：" + providerTradeNo;
    store.addOrderEvent(order.orderNo(), msg);

    PaymentFulfillmentHook hook = fulfillmentHook.getIfAvailable();
    if (hook != null) {
      hook.onOrderPaid(order.orderNo(), order.deliveryType());
    }
  }

  private String buildNotifyUrl(PaymentChannel channel) {
    String base = properties.getNotifyBaseUrl();
    if (base.isBlank()) return "";
    String clean = base.endsWith("/") ? base.substring(0, base.length() - 1) : base;
    return switch (channel) {
      case ALIPAY -> clean + "/api/v1/payments/notify/alipay";
      case WECHAT -> clean + "/api/v1/payments/notify/wechat";
      case MANUAL_QR -> "";
    };
  }

  private static String generatePaymentNo(PaymentChannel channel) {
    String prefix = switch (channel) {
      case ALIPAY -> "AP";
      case WECHAT -> "WX";
      case MANUAL_QR -> "MQ";
    };
    int rand = ThreadLocalRandom.current().nextInt(100000, 1000000);
    return prefix + PAY_NO_TIME.format(Instant.now()) + rand;
  }

  private void safeLogApi(String op, Integer statusCode, Map<String, Object> details) {
    try {
      store.logApi(op, statusCode, details);
    } catch (Exception e) {
      log.debug("Failed to record api_logs for {}: {}", op, e.getMessage());
    }
  }

  private static PaymentTransactionView toView(PaymentStore.TxRow tx) {
    return new PaymentTransactionView(
      tx.paymentNo(),
      tx.orderNo().toString(),
      tx.channel(),
      tx.status(),
      tx.amount(),
      tx.providerTradeNo(),
      tx.confirmedBy(),
      tx.paidAt(),
      tx.createdAt()
    );
  }
}

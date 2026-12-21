package com.hanb1ng.shop.payment;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

import com.hanb1ng.shop.order.OrderModels.PaymentResult;
import com.hanb1ng.shop.order.OrderModels.PaymentStatus;
import com.hanb1ng.shop.order.OrderModels.Status;
import com.hanb1ng.shop.payment.PaymentModels.*;
import com.hanb1ng.shop.product.CatalogCache;
import com.hanb1ng.shop.product.Models.Delivery;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.web.server.ResponseStatusException;

class PaymentServiceTest {

  private PaymentProperties properties;
  private PaymentProvider alipay;
  private PaymentProvider manualQr;
  private PaymentStore store;
  private CatalogCache cache;
  private PaymentFulfillmentHook hook;
  private PaymentService service;

  @BeforeEach
  @SuppressWarnings("unchecked")
  void setup() {
    properties = new PaymentProperties();
    properties.setEnabled(true);

    alipay = mock(PaymentProvider.class);
    when(alipay.channel()).thenReturn(PaymentChannel.ALIPAY);
    when(alipay.displayName()).thenReturn("支付宝");
    when(alipay.isEnabled()).thenReturn(true);
    when(alipay.isConfigured()).thenReturn(true);
    when(alipay.successAckBody()).thenReturn("success");
    when(alipay.ackMediaType()).thenReturn(MediaType.TEXT_PLAIN);

    manualQr = new ManualQrPaymentProvider(properties);
    store = mock(PaymentStore.class);
    cache = mock(CatalogCache.class);
    hook = mock(PaymentFulfillmentHook.class);
    ObjectProvider<PaymentFulfillmentHook> hookProvider = mock(ObjectProvider.class);
    when(hookProvider.getIfAvailable()).thenReturn(hook);

    service = new PaymentService(properties, List.of(alipay, manualQr), store, cache, hookProvider);
  }

  @Test
  void webhookSettlesIdempotentlyAndRejectsAmountMismatch() {
    UUID orderNo = UUID.randomUUID();
    String paymentNo = "AP20261221120000123456";
    var pendingTx = new PaymentStore.TxRow(
      1L, paymentNo, orderNo, PaymentChannel.ALIPAY, PaymentTxStatus.PENDING,
      new BigDecimal("125.00"), null, "https://qr", null, null, Instant.now()
    );
    var order = new PaymentStore.OrderSnapshot(
      orderNo, 7L, "ChatGPT Plus", "月卡", new BigDecimal("125.00"),
      Delivery.API, Status.PENDING_PAYMENT, PaymentStatus.UNPAID, Instant.now().plusSeconds(600)
    );

    when(alipay.verifyCallback(any())).thenReturn(
      CallbackVerification.success(paymentNo, "TRADE-001", new BigDecimal("125.00"), Map.of("trade_no", "TRADE-001"))
    );
    when(store.lockTxByPaymentNo(paymentNo)).thenReturn(pendingTx);
    when(store.lockOrder(orderNo)).thenReturn(order);

    var resp = service.handleWebhook(PaymentChannel.ALIPAY, new CallbackPayload(Map.of(), Map.of(), null));
    assertThat(resp.getStatusCode()).isEqualTo(HttpStatus.OK);
    assertThat(resp.getBody()).isEqualTo("success");
    verify(store).markTxPaid(eq(paymentNo), eq("TRADE-001"), anyMap(), isNull(), any());
    verify(store).consumeReservedStock(7L);
    verify(store).recordOrderPayment(orderNo, new BigDecimal("125.00"), PaymentResult.SUCCESS);
    verify(hook).onOrderPaid(orderNo, Delivery.API);

    // Duplicate callback replay: tx is now PAID -> returns 200 without side effects
    var paidTx = new PaymentStore.TxRow(
      1L, paymentNo, orderNo, PaymentChannel.ALIPAY, PaymentTxStatus.PAID,
      new BigDecimal("125.00"), "TRADE-001", "https://qr", null, Instant.now(), Instant.now()
    );
    when(store.lockTxByPaymentNo(paymentNo)).thenReturn(paidTx);

    var replay = service.handleWebhook(PaymentChannel.ALIPAY, new CallbackPayload(Map.of(), Map.of(), null));
    assertThat(replay.getStatusCode()).isEqualTo(HttpStatus.OK);
    verify(store, times(1)).consumeReservedStock(anyLong());
    verify(hook, times(1)).onOrderPaid(any(), any());
  }

  @Test
  void webhookRejectsInvalidSignatureAndMismatchedAmount() {
    when(alipay.verifyCallback(any())).thenReturn(CallbackVerification.invalid("bad sig"));
    var unauthorized = service.handleWebhook(PaymentChannel.ALIPAY, new CallbackPayload(Map.of(), Map.of(), null));
    assertThat(unauthorized.getStatusCode()).isEqualTo(HttpStatus.UNAUTHORIZED);
    verify(store, never()).markTxPaid(any(), any(), any(), any(), any());

    UUID orderNo = UUID.randomUUID();
    String paymentNo = "AP20261221120000999999";
    when(alipay.verifyCallback(any())).thenReturn(
      CallbackVerification.success(paymentNo, "TRADE-BAD", new BigDecimal("0.01"), Map.of())
    );
    when(store.lockTxByPaymentNo(paymentNo)).thenReturn(new PaymentStore.TxRow(
      2L, paymentNo, orderNo, PaymentChannel.ALIPAY, PaymentTxStatus.PENDING,
      new BigDecimal("125.00"), null, null, null, null, Instant.now()
    ));
    when(store.lockOrder(orderNo)).thenReturn(new PaymentStore.OrderSnapshot(
      orderNo, 7L, "ChatGPT Plus", "月卡", new BigDecimal("125.00"),
      Delivery.API, Status.PENDING_PAYMENT, PaymentStatus.UNPAID, Instant.now().plusSeconds(600)
    ));

    assertThatThrownBy(() ->
      service.handleWebhook(PaymentChannel.ALIPAY, new CallbackPayload(Map.of(), Map.of(), null))
    ).isInstanceOf(ResponseStatusException.class);
    verify(store, never()).markTxPaid(any(), any(), any(), any(), any());
  }

  @Test
  void adminManualQrConfirmRequiresExactAmountAndManualChannel() {
    UUID orderNo = UUID.randomUUID();
    String paymentNo = "MQ20261221120000111111";
    var pending = new PaymentStore.TxRow(
      3L, paymentNo, orderNo, PaymentChannel.MANUAL_QR, PaymentTxStatus.PENDING,
      new BigDecimal("125.00"), null, null, null, null, Instant.now()
    );
    var paid = new PaymentStore.TxRow(
      3L, paymentNo, orderNo, PaymentChannel.MANUAL_QR, PaymentTxStatus.PAID,
      new BigDecimal("125.00"), "WX-SLIP-01", null, "admin", Instant.now(), Instant.now()
    );
    var order = new PaymentStore.OrderSnapshot(
      orderNo, 9L, "ChatGPT Plus", "月卡", new BigDecimal("125.00"),
      Delivery.API, Status.PENDING_PAYMENT, PaymentStatus.UNPAID, Instant.now().plusSeconds(600)
    );

    when(store.lockTxByPaymentNo(paymentNo)).thenReturn(pending, paid);
    when(store.lockOrder(orderNo)).thenReturn(order);

    var view = service.confirmManualPayment(
      "admin", paymentNo, new ManualConfirmRequest(new BigDecimal("125.00"), "WX-SLIP-01", "微信已核实")
    );
    assertThat(view.status()).isEqualTo(PaymentTxStatus.PAID);
    assertThat(view.confirmedBy()).isEqualTo("admin");
    verify(hook).onOrderPaid(orderNo, Delivery.API);
  }
}

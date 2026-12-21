package com.hanb1ng.shop.procurement;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

import com.hanb1ng.shop.pricing.PricingModels.DefaultMarkupMode;
import com.hanb1ng.shop.pricing.PricingModels.PricingSettings;
import com.hanb1ng.shop.pricing.PricingService;
import com.hanb1ng.shop.procurement.ProcurementModels.ProcurementStatus;
import com.hanb1ng.shop.supplier.HongyuClient;
import com.hanb1ng.shop.supplier.HongyuClient.HongyuOrderResult;
import com.hanb1ng.shop.supplier.HongyuClient.SupplierTimeoutException;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class ProcurementServiceTest {

  private ProcurementProperties properties;
  private ProcurementStore store;
  private HongyuClient hongyu;
  private PricingService pricing;
  private RequestNoGenerator requestNos;
  private ProcurementService service;

  @BeforeEach
  void setup() {
    properties = new ProcurementProperties();
    store = mock(ProcurementStore.class);
    hongyu = mock(HongyuClient.class);
    pricing = mock(PricingService.class);
    requestNos = new RequestNoGenerator();
    when(pricing.getSettings()).thenReturn(
      new PricingSettings(DefaultMarkupMode.FIXED_MARKUP, new BigDecimal("10.00"), new BigDecimal("1.00"), Instant.now())
    );
    service = new ProcurementService(properties, store, hongyu, pricing, requestNos);
  }

  @Test
  void requestNoGeneratorProduces18DigitUniqueNumbers() {
    Set<String> seen = new HashSet<>();
    for (int i = 0; i < 500; i++) {
      String no = requestNos.next();
      assertThat(no).matches("^[0-9]{18}$");
      seen.add(no);
    }
    assertThat(seen).hasSizeGreaterThan(490);
  }

  @Test
  void defaultDisabledOrUnwhitelistedProductStaysManual() {
    UUID orderNo = UUID.randomUUID();
    when(store.findPaidOrder(orderNo)).thenReturn(
      new ProcurementStore.PaidOrderContext(orderNo, "chatgpt-plus", new BigDecimal("125.00"), "u@test.com", Map.of())
    );
    when(store.findSupplierTargetBySlug("chatgpt-plus")).thenReturn(
      new ProcurementStore.SupplierTarget(10L, "HONGYU", "51", true, false, null)
    );
    when(hongyu.isMerchantConfigured()).thenReturn(true);

    // Default properties.enabled=false -> manual review, zero Hongyu calls
    service.fulfillApiOrder(orderNo);
    verify(store).markShopOrderManualReview(eq(orderNo), contains("保留人工处理"));
    verify(hongyu, never()).quoteTotalCost(any(), anyInt());
    verify(hongyu, never()).createOrder(any(), any(), anyInt(), any(), any());

    // Even when global enabled=true, product autoProcureEnabled=false -> manual review!
    properties.setEnabled(true);
    properties.setDryRun(false);
    service.fulfillApiOrder(orderNo);
    verify(store, times(2)).markShopOrderManualReview(eq(orderNo), contains("保留人工处理"));
    verify(hongyu, never()).createOrder(any(), any(), anyInt(), any(), any());
  }

  @Test
  void circuitBreakerBlocksProcurementAndHidesCostFromBuyer() {
    properties.setEnabled(true);
    properties.setDryRun(false);
    properties.setMinProfitAmount(new BigDecimal("5.00"));

    UUID orderNo = UUID.randomUUID();
    when(store.findPaidOrder(orderNo)).thenReturn(
      new ProcurementStore.PaidOrderContext(orderNo, "chatgpt-plus", new BigDecimal("125.00"), "u@test.com", Map.of())
    );
    when(store.findSupplierTargetBySlug("chatgpt-plus")).thenReturn(
      new ProcurementStore.SupplierTarget(10L, "HONGYU", "51", true, true, new BigDecimal("5.00"))
    );
    when(hongyu.isMerchantConfigured()).thenReturn(true);
    when(hongyu.quoteTotalCost("51", 1)).thenReturn(new BigDecimal("122.00")); // profit=3.00 < 5.00!

    service.fulfillApiOrder(orderNo);

    verify(store).markCircuitBroken(
      argThat(r -> r.matches("^[0-9]{18}$")),
      eq(new BigDecimal("122.00")),
      eq(new BigDecimal("5.00")),
      contains("最低利润熔断")
    );
    verify(store).markShopOrderManualReview(eq(orderNo), argThat(msg -> !msg.contains("122.00")));
    verify(hongyu, never()).createOrder(any(), any(), anyInt(), any(), any());
  }

  @Test
  void timeoutSchedulesQueryFirstAndReconcilesWithoutDuplicateCreate() {
    properties.setEnabled(true);
    properties.setDryRun(false);
    properties.setMinProfitAmount(new BigDecimal("1.00"));

    UUID orderNo = UUID.randomUUID();
    when(store.findPaidOrder(orderNo)).thenReturn(
      new ProcurementStore.PaidOrderContext(orderNo, "chatgpt-plus", new BigDecimal("125.00"), "u@test.com", Map.of())
    );
    when(store.findSupplierTargetBySlug("chatgpt-plus")).thenReturn(
      new ProcurementStore.SupplierTarget(10L, "HONGYU", "51", true, true, null)
    );
    when(hongyu.isMerchantConfigured()).thenReturn(true);
    when(hongyu.quoteTotalCost("51", 1)).thenReturn(new BigDecimal("100.00"));
    when(hongyu.createOrder(any(), eq("51"), eq(1), eq("u@test.com"), anyMap()))
      .thenThrow(new SupplierTimeoutException("read timed out", new RuntimeException("timeout")));

    service.fulfillApiOrder(orderNo);

    verify(store).insertPending(argThat(r -> r.matches("^[0-9]{18}$")), eq(orderNo), eq("HONGYU"), eq("51"), eq(1), eq(new BigDecimal("125.00")));
    verify(store).markTimeout(argThat(r -> r.matches("^[0-9]{18}$")), contains("下单超时待查单"), any(), eq(0));
    verify(store).markShopOrderUnknown(eq(orderNo), any(), anyString());

    // Reconcile queries Hongyu first and delivers without re-submitting createOrder
    String reqNo = "261221120000123456";
    var timeoutRow = new ProcurementStore.ProcurementRow(
      1L, reqNo, orderNo, "HONGYU", "51", 1, new BigDecimal("125.00"),
      new BigDecimal("100.00"), new BigDecimal("1.00"), ProcurementStatus.UNKNOWN_TIMEOUT,
      null, "timeout", null, Instant.now().minusSeconds(1), 0, Instant.now(), Instant.now()
    );
    var deliveredRow = new ProcurementStore.ProcurementRow(
      1L, reqNo, orderNo, "HONGYU", "51", 1, new BigDecimal("125.00"),
      new BigDecimal("100.00"), new BigDecimal("1.00"), ProcurementStatus.DELIVERED,
      "HY-999", null, "KEY-XYZ", null, 1, Instant.now(), Instant.now()
    );
    when(store.lockByRequestNo(reqNo)).thenReturn(timeoutRow, deliveredRow);
    when(hongyu.queryOrder(reqNo)).thenReturn(
      new HongyuOrderResult(reqNo, "HY-999", "SUCCESS", true, false, "KEY-XYZ", "ok")
    );

    var result = service.reconcileByRequestNo(reqNo);
    assertThat(result.status()).isEqualTo(ProcurementStatus.DELIVERED);
    verify(hongyu).queryOrder(reqNo);
    verify(hongyu, times(1)).createOrder(any(), any(), anyInt(), any(), any());
    verify(store).markDelivered(reqNo, "HY-999", "KEY-XYZ");
    verify(store).completeShopOrder(eq(orderNo), eq("KEY-XYZ"), anyString());
  }
}

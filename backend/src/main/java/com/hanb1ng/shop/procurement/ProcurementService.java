package com.hanb1ng.shop.procurement;

import com.hanb1ng.shop.payment.PaymentFulfillmentHook;
import com.hanb1ng.shop.pricing.PricingService;
import com.hanb1ng.shop.procurement.ProcurementModels.*;
import com.hanb1ng.shop.product.Models.Delivery;
import com.hanb1ng.shop.supplier.HongyuClient;
import com.hanb1ng.shop.supplier.HongyuClient.HongyuOrderResult;
import com.hanb1ng.shop.supplier.HongyuClient.SupplierFetchException;
import com.hanb1ng.shop.supplier.HongyuClient.SupplierTimeoutException;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

@Service
public class ProcurementService implements PaymentFulfillmentHook {

  private static final Logger log = LoggerFactory.getLogger(ProcurementService.class);

  private final ProcurementProperties properties;
  private final ProcurementStore store;
  private final HongyuClient hongyu;
  private final PricingService pricing;
  private final RequestNoGenerator requestNos;

  public ProcurementService(
    ProcurementProperties properties,
    ProcurementStore store,
    HongyuClient hongyu,
    PricingService pricing,
    RequestNoGenerator requestNos
  ) {
    this.properties = properties;
    this.store = store;
    this.hongyu = hongyu;
    this.pricing = pricing;
    this.requestNos = requestNos;
  }

  @Override
  @Transactional
  public void onOrderPaid(UUID orderNo, Delivery deliveryType) {
    switch (deliveryType) {
      case DOWNLOAD -> store.completeShopOrder(orderNo, "文件已就绪，可前往订单详情下载", "数字文件下载已自动开放");
      case LICENSE_KEY -> {
        String code = store.consumeReservedLicenseCode(orderNo);
        if (code == null || code.isBlank()) {
          store.markShopOrderManualReview(orderNo, "本地卡密库存未命中，已转人工处理");
        } else {
          store.completeShopOrder(orderNo, code, "卡密已自动交付");
        }
      }
      case MANUAL -> store.addOrderEvent(orderNo, "订单已支付，等待管理员人工处理交付");
      case API -> fulfillApiOrder(orderNo);
      case CONTACT -> store.markShopOrderManualReview(orderNo, "联系类商品已转人工跟进");
    }
  }

  @Transactional
  public void fulfillApiOrder(UUID orderNo) {
    var order = store.findPaidOrder(orderNo);
    if (order == null) return;

    var target = store.findSupplierTargetBySlug(order.slug());
    if (target == null || !target.remoteActive()) {
      store.markShopOrderManualReview(orderNo, "订单已转人工发货处理");
      return;
    }

    // 3-layer safety gate: global switch + per-product whitelist + merchant credentials
    if (!properties.isEnabled() || !target.autoProcureEnabled() || !hongyu.isMerchantConfigured()) {
      store.markShopOrderManualReview(orderNo, "自动采购未开启（保留人工处理），等待管理员发货");
      return;
    }

    // Idempotency check: never create duplicate procurement for the same shop order
    var existing = store.findByOrderNo(orderNo);
    if (existing != null) {
      if (existing.status() == ProcurementStatus.DELIVERED) {
        return;
      }
      if (existing.status() == ProcurementStatus.UNKNOWN_TIMEOUT || existing.status() == ProcurementStatus.SUBMITTED) {
        reconcileRow(existing);
      }
      return;
    }

    // Step 1: Persist unique 18-digit request_no BEFORE any external Hongyu call
    String requestNo = requestNos.next();
    store.insertPending(requestNo, orderNo, target.supplierCode(), target.externalId(), 1, order.amount());

    // Step 2: Real-time merchant valuation & minimum profit circuit breaker
    BigDecimal quotedCost;
    try {
      quotedCost = hongyu.quoteTotalCost(target.externalId(), 1);
    } catch (SupplierFetchException e) {
      log.warn("Hongyu valuation failed for order {} (request_no={}): {}", orderNo, requestNo, e.getMessage());
      store.markFailed(requestNo, null, "实时询价失败: " + e.getMessage());
      store.markShopOrderManualReview(orderNo, "订单已转人工审核发货");
      return;
    }

    BigDecimal requiredProfit = effectiveMinProfit(target.minProfitAmount());
    BigDecimal actualProfit = order.amount().subtract(quotedCost).setScale(2, RoundingMode.HALF_UP);
    if (actualProfit.compareTo(requiredProfit) < 0) {
      String internalReason = String.format(
        "最低利润熔断: 售价=%s, 询价成本=%s, 实际毛利=%s < 最低要求=%s",
        order.amount().toPlainString(),
        quotedCost.toPlainString(),
        actualProfit.toPlainString(),
        requiredProfit.toPlainString()
      );
      log.warn("Circuit breaker tripped for order {} (request_no={}): {}", orderNo, requestNo, internalReason);
      store.markCircuitBroken(requestNo, quotedCost, requiredProfit, internalReason);
      // Buyer-safe event: never leak cost or profit floor to buyer!
      store.markShopOrderManualReview(orderNo, "订单已转人工审核发货");
      return;
    }

    store.markQuoted(requestNo, quotedCost, requiredProfit);

    // Step 3: Extra dry-run safety latch
    if (properties.isDryRun()) {
      store.markManualFallback(requestNo, "DRY_RUN_MODE: 询价与利润校验通过，因演练模式未发起真实采购");
      store.markShopOrderManualReview(orderNo, "订单已转人工审核发货");
      return;
    }

    // Step 4: Submit procurement order with 18-digit request_no
    store.markSubmitted(requestNo);
    try {
      HongyuOrderResult res = hongyu.createOrder(requestNo, target.externalId(), 1, order.contact(), order.fields());
      applySupplierResult(requestNo, orderNo, res, 0);
    } catch (SupplierTimeoutException e) {
      Instant nextQueryAt = Instant.now().plus(Duration.ofSeconds(properties.getQueryRetryIntervalSeconds()));
      log.warn("Hongyu createOrder timed out for request_no={}; scheduling query-first check at {}", requestNo, nextQueryAt);
      store.markTimeout(requestNo, "下单超时待查单: " + e.getMessage(), nextQueryAt, 0);
      store.markShopOrderUnknown(orderNo, nextQueryAt, "供应商处理中，正在核验交付结果");
    } catch (SupplierFetchException e) {
      log.warn("Hongyu createOrder rejected for request_no={}: {}", requestNo, e.getMessage());
      store.markFailed(requestNo, null, "供应商下单拒绝: " + e.getMessage());
      store.markShopOrderManualReview(orderNo, "订单已转人工处理");
    }
  }

  @Scheduled(fixedDelay = 5000)
  @Transactional
  public void reconcileTimeoutOrders() {
    if (!hongyu.isMerchantConfigured()) return;
    List<ProcurementStore.ProcurementRow> due = store.lockDueTimeouts(50);
    for (var row : due) {
      reconcileRow(row);
    }
  }

  @Transactional
  public ProcurementOrderView reconcileByRequestNo(String requestNo) {
    var row = store.lockByRequestNo(requestNo);
    if (row == null) {
      throw new ResponseStatusException(HttpStatus.NOT_FOUND, "采购单不存在");
    }
    if (row.status() == ProcurementStatus.DELIVERED) {
      return ProcurementStore.toView(row);
    }
    if (!hongyu.isMerchantConfigured()) {
      throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, "鸿宇商户密钥未配置，无法查单");
    }
    reconcileRow(row);
    return ProcurementStore.toView(store.lockByRequestNo(requestNo));
  }

  public ProcurementConfigView getConfig() {
    return new ProcurementConfigView(
      properties.isEnabled(),
      properties.isDryRun(),
      hongyu.isMerchantConfigured(),
      properties.getMinProfitAmount().setScale(2, RoundingMode.HALF_UP),
      properties.getMaxQueryAttempts(),
      properties.getQueryRetryIntervalSeconds(),
      store.countWhitelistedProducts()
    );
  }

  public List<SupplierProductPolicyView> listProductPolicies() {
    return store.listProductPolicies();
  }

  @Transactional
  public List<SupplierProductPolicyView> updateProductPolicy(long productId, UpdateProductPolicyInput input) {
    BigDecimal floor = input.minProfitAmount() == null
      ? null
      : input.minProfitAmount().setScale(2, RoundingMode.HALF_UP);
    if (!store.updateProductPolicy(productId, input.autoProcureEnabled(), floor)) {
      throw new ResponseStatusException(HttpStatus.NOT_FOUND, "供应商映射商品不存在");
    }
    return store.listProductPolicies();
  }

  public List<ProcurementOrderView> listProcurementOrders() {
    return store.listProcurementOrders(100);
  }

  private void reconcileRow(ProcurementStore.ProcurementRow row) {
    int attempts = row.queryAttempts() + 1;
    try {
      HongyuOrderResult res = hongyu.queryOrder(row.requestNo());
      applySupplierResult(row.requestNo(), row.orderNo(), res, attempts);
    } catch (SupplierFetchException e) {
      if (attempts >= properties.getMaxQueryAttempts()) {
        store.markFailed(row.requestNo(), row.supplierOrderNo(), "查单重试耗尽转人工: " + e.getMessage());
        store.markShopOrderManualReview(row.orderNo(), "供应商查单超时，订单已转人工处理");
      } else {
        Instant nextAt = Instant.now().plus(Duration.ofSeconds(properties.getQueryRetryIntervalSeconds()));
        store.markTimeout(row.requestNo(), "查单异常待重试(" + attempts + "): " + e.getMessage(), nextAt, attempts);
        store.markShopOrderUnknown(row.orderNo(), nextAt, "供应商查单重试中");
      }
    }
  }

  private void applySupplierResult(String requestNo, UUID orderNo, HongyuOrderResult res, int attempts) {
    if (res.delivered()) {
      String payload = (res.deliveryContent() == null || res.deliveryContent().isBlank())
        ? "供应商已交付（单号：" + (res.supplierOrderNo() == null ? requestNo : res.supplierOrderNo()) + "）"
        : res.deliveryContent();
      store.markDelivered(requestNo, res.supplierOrderNo(), payload);
      store.completeShopOrder(orderNo, payload, "供应商已自动交付");
      return;
    }
    if (res.failed()) {
      String reason = "供应商订单失败: " + (res.message() == null ? res.remoteStatus() : res.message());
      store.markFailed(requestNo, res.supplierOrderNo(), reason);
      store.markShopOrderManualReview(orderNo, "供应商未能完成交付，订单已转人工处理");
      return;
    }
    if (attempts >= properties.getMaxQueryAttempts()) {
      store.markFailed(requestNo, res.supplierOrderNo(), "供应商处理超时，查单次数已达上限，转人工核实");
      store.markShopOrderManualReview(orderNo, "订单已转人工核实处理");
    } else {
      Instant nextAt = Instant.now().plus(Duration.ofSeconds(properties.getQueryRetryIntervalSeconds()));
      store.markTimeout(requestNo, "供应商处理中(" + res.remoteStatus() + ")", nextAt, attempts);
      store.markShopOrderUnknown(orderNo, nextAt, "供应商处理中，等待结果核验");
    }
  }

  private BigDecimal effectiveMinProfit(BigDecimal productFloor) {
    BigDecimal floor = properties.getMinProfitAmount() == null ? BigDecimal.ZERO : properties.getMinProfitAmount();
    var pricingSettings = pricing.getSettings();
    if (pricingSettings != null && pricingSettings.minMarkup() != null && pricingSettings.minMarkup().compareTo(floor) > 0) {
      floor = pricingSettings.minMarkup();
    }
    if (productFloor != null && productFloor.compareTo(floor) > 0) {
      floor = productFloor;
    }
    return floor.setScale(2, RoundingMode.HALF_UP);
  }
}

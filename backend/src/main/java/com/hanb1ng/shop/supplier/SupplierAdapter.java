package com.hanb1ng.shop.supplier;

import com.hanb1ng.shop.pricing.PricingService;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.env.Environment;
import org.springframework.core.env.Profiles;
import org.springframework.stereotype.Component;

public interface SupplierAdapter {
  String DEFAULT_UNAVAILABLE_REASON = "当前展示实时公开参考价，直购尚未开启，请点击私信确认充值/购买";
  String OUT_OF_STOCK_REASON = "供应商侧暂时缺货或维护中";
  String COST_INVERSION_REASON = "价格校验中，暂不可直购，请私信确认报价";

  boolean available(long productId);

  default String unavailableReason(long productId) {
    return DEFAULT_UNAVAILABLE_REASON;
  }
}

@Component
class HongyuSupplierAdapter implements SupplierAdapter {

  private final SupplierMapper db;
  private final PricingService pricing;
  private final boolean ordersEnabled;

  HongyuSupplierAdapter(
    SupplierMapper db,
    PricingService pricing,
    @Value("${shop.orders.enabled:false}") boolean simulatedOrders,
    @Value("${shop.payment.enabled:false}") boolean realPayments,
    Environment environment
  ) {
    this.db = db;
    this.pricing = pricing;
    boolean sim = simulatedOrders && !environment.acceptsProfiles(Profiles.of("prod"));
    this.ordersEnabled = sim || realPayments;
  }

  @Override
  public boolean available(long productId) {
    if (pricing.hasCostInversion(productId)) return false;
    if (!ordersEnabled) return false;
    var mapped = db.findByProductId(productId);
    return mapped == null || mapped.remoteActive();
  }

  @Override
  public String unavailableReason(long productId) {
    if (pricing.hasCostInversion(productId)) {
      return COST_INVERSION_REASON;
    }
    var mapped = db.findByProductId(productId);
    if (mapped != null && !mapped.remoteActive()) {
      return OUT_OF_STOCK_REASON;
    }
    return DEFAULT_UNAVAILABLE_REASON;
  }
}

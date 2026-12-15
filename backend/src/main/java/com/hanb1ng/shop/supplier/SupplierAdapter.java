package com.hanb1ng.shop.supplier;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.env.Environment;
import org.springframework.core.env.Profiles;
import org.springframework.stereotype.Component;

public interface SupplierAdapter {
  String DEFAULT_UNAVAILABLE_REASON = "当前展示实时公开参考价，直购尚未开启，请点击私信确认充值/购买";
  String OUT_OF_STOCK_REASON = "供应商侧暂时缺货或维护中";

  boolean available(long productId);

  default String unavailableReason(long productId) {
    return DEFAULT_UNAVAILABLE_REASON;
  }
}

@Component
class HongyuSupplierAdapter implements SupplierAdapter {

  private final SupplierMapper db;
  private final boolean simulatedOrders;

  HongyuSupplierAdapter(SupplierMapper db, @Value("${shop.orders.enabled:false}") boolean simulatedOrders, Environment environment) {
    this.db = db;
    this.simulatedOrders = simulatedOrders && !environment.acceptsProfiles(Profiles.of("prod"));
  }

  @Override
  public boolean available(long productId) {
    if (!simulatedOrders) return false;
    var mapped = db.findByProductId(productId);
    return mapped == null || mapped.remoteActive();
  }

  @Override
  public String unavailableReason(long productId) {
    var mapped = db.findByProductId(productId);
    if (mapped != null && !mapped.remoteActive()) {
      return OUT_OF_STOCK_REASON;
    }
    return DEFAULT_UNAVAILABLE_REASON;
  }
}

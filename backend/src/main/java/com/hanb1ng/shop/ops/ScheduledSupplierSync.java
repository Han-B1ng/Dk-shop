package com.hanb1ng.shop.ops;

import com.hanb1ng.shop.supplier.SupplierSyncService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

@Component
@ConditionalOnProperty(
  name = "shop.supplier.scheduled-sync-enabled",
  havingValue = "true",
  matchIfMissing = false
)
public class ScheduledSupplierSync {

  private static final Logger log = LoggerFactory.getLogger(ScheduledSupplierSync.class);

  private final SupplierSyncService supplierSync;
  private final OpsMapper db;
  private final OpsNotifier notifier;

  public ScheduledSupplierSync(SupplierSyncService supplierSync, OpsMapper db, OpsNotifier notifier) {
    this.supplierSync = supplierSync;
    this.db = db;
    this.notifier = notifier;
  }

  @Scheduled(initialDelayString = "PT45M", fixedDelayString = "PT1H")
  public void syncAndCheckInversions() {
    try {
      supplierSync.sync(true);
      var inverted = db.findInvertedProducts();
      if (!inverted.isEmpty()) {
        notifier.notifyPriceInversion(inverted);
      }
    } catch (Exception e) {
      log.warn("Scheduled supplier price sync degraded gracefully: {}", e.getMessage());
    }
  }
}

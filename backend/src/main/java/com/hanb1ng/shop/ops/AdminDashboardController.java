package com.hanb1ng.shop.ops;

import static com.hanb1ng.shop.ops.OpsModels.*;

import com.hanb1ng.shop.analytics.AnalyticsService;
import com.hanb1ng.shop.finance.FinanceService;
import com.hanb1ng.shop.supplier.SupplierSyncService;
import com.hanb1ng.shop.support.SupportProperties;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/v1/admin")
public class AdminDashboardController {

  private final OpsMapper db;
  private final SupplierSyncService supplierSync;
  private final OpsNotifier notifier;
  private final SupportProperties supportProps;
  private final AnalyticsService analytics;
  private final FinanceService finance;
  private final boolean scheduledSyncEnabled;

  AdminDashboardController(
    OpsMapper db,
    SupplierSyncService supplierSync,
    OpsNotifier notifier,
    SupportProperties supportProps,
    AnalyticsService analytics,
    FinanceService finance,
    @Value("${shop.supplier.scheduled-sync-enabled:false}") boolean scheduledSyncEnabled
  ) {
    this.db = db;
    this.supplierSync = supplierSync;
    this.notifier = notifier;
    this.supportProps = supportProps;
    this.analytics = analytics;
    this.finance = finance;
    this.scheduledSyncEnabled = scheduledSyncEnabled;
  }

  @GetMapping("/dashboard")
  public DashboardSummary dashboard() {
    PublishedProductStats stats = db.publishedProductStats();
    if (stats == null) {
      stats = new PublishedProductStats(0, 0, 0, 0);
    }
    var monthFinance = finance.currentMonthTotals();
    return new DashboardSummary(
      stats,
      db.countPendingTickets(),
      db.countPendingServiceRequests(),
      db.countHumanSupportSessions(),
      db.findInvertedProducts(),
      db.countOutOfStockSupplierProducts(),
      supplierSync.status(),
      new OpsStatus(
        notifier.emailConfigured(),
        notifier.webhookConfigured(),
        supportProps.deepSeekEnabled(),
        supportProps.deepSeekEnabled() ? supportProps.getModel() : "local-assistant",
        scheduledSyncEnabled
      ),
      analytics.todayPv(),
      analytics.todayUv(),
      monthFinance.revenue(),
      monthFinance.netProfit()
    );
  }

  @PostMapping("/ops/notify-test")
  public NotifyTestResult notifyTest() {
    return notifier.sendTestNotification();
  }
}

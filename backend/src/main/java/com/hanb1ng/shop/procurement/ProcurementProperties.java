package com.hanb1ng.shop.procurement;

import java.math.BigDecimal;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

@Component
@ConfigurationProperties(prefix = "shop.procurement")
public class ProcurementProperties {

  /**
   * Global kill switch for Hongyu auto-procurement. Defaults to false (manual fulfillment).
   */
  private boolean enabled = false;

  /**
   * Extra safety latch: even when enabled=true and product whitelisted, dryRun=true prevents real
   * outbound order creation and falls back to manual fulfillment after valuation check.
   */
  private boolean dryRun = true;

  /**
   * Minimum profit floor in CNY. Effective floor is max(this, pricingSettings.minMarkup, product.minProfitAmount).
   */
  private BigDecimal minProfitAmount = new BigDecimal("1.00");

  private int maxQueryAttempts = 6;
  private long queryRetryIntervalSeconds = 15;

  public boolean isEnabled() {
    return enabled;
  }

  public void setEnabled(boolean enabled) {
    this.enabled = enabled;
  }

  public boolean isDryRun() {
    return dryRun;
  }

  public void setDryRun(boolean dryRun) {
    this.dryRun = dryRun;
  }

  public BigDecimal getMinProfitAmount() {
    return minProfitAmount;
  }

  public void setMinProfitAmount(BigDecimal minProfitAmount) {
    this.minProfitAmount = minProfitAmount == null ? BigDecimal.ZERO : minProfitAmount;
  }

  public int getMaxQueryAttempts() {
    return maxQueryAttempts;
  }

  public void setMaxQueryAttempts(int maxQueryAttempts) {
    this.maxQueryAttempts = Math.max(1, maxQueryAttempts);
  }

  public long getQueryRetryIntervalSeconds() {
    return queryRetryIntervalSeconds;
  }

  public void setQueryRetryIntervalSeconds(long queryRetryIntervalSeconds) {
    this.queryRetryIntervalSeconds = Math.max(5, queryRetryIntervalSeconds);
  }
}

package com.hanb1ng.shop.analytics;

import io.swagger.v3.oas.annotations.media.Schema;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;

public final class AnalyticsModels {

  private AnalyticsModels() {}

  public enum EventType {
    PAGE_VIEW,
    PRODUCT_VIEW,
    INQUIRY_CLICK,
  }

  public record TrackEventInput(
    String eventType,
    String route,
    String referrerHost,
    String productSlug,
    String productTitle
  ) {}

  @Schema(requiredProperties = { "date", "pv", "uv" })
  public record DailyTrendPoint(LocalDate date, long pv, long uv) {}

  @Schema(requiredProperties = { "source", "pv", "uv", "ratio" })
  public record SourceStat(String source, long pv, long uv, BigDecimal ratio) {}

  @Schema(requiredProperties = { "productSlug", "productTitle", "views", "inquiryClicks" })
  public record TopProductStat(
    String productSlug,
    String productTitle,
    long views,
    long inquiryClicks
  ) {}

  @Schema(
    requiredProperties = {
      "days",
      "todayPv",
      "todayUv",
      "totalPv",
      "totalUv",
      "dailyTrend",
      "sources",
      "topProducts",
    }
  )
  public record AnalyticsOverview(
    int days,
    long todayPv,
    long todayUv,
    long totalPv,
    long totalUv,
    List<DailyTrendPoint> dailyTrend,
    List<SourceStat> sources,
    List<TopProductStat> topProducts
  ) {}
}

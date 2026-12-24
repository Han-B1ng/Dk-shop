package com.hanb1ng.shop.finance;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;

public final class FinanceModels {

  private FinanceModels() {}

  public enum RecordType {
    SALE_INCOME,
    REFUND,
    EXPENSE,
  }

  public enum FinanceCategory {
    AI_GOODS,
    RECHARGE,
    CUSTOM_SERVICE,
    DIGITAL_SELF,
    OTHER,
  }

  public enum PaymentMethod {
    WECHAT,
    ALIPAY,
    USDT,
    BANK,
    OTHER,
  }

  public record FinanceRecordInput(
    @NotNull LocalDate recordDate,
    @NotNull RecordType recordType,
    @NotNull FinanceCategory category,
    @NotBlank @Size(max = 160) String title,
    @Size(max = 120) String productSlug,
    @Size(max = 160) String customerContact,
    @NotNull @DecimalMin("0.00") BigDecimal revenueAmount,
    @NotNull @DecimalMin("0.00") BigDecimal costAmount,
    @NotNull @DecimalMin("0.00") BigDecimal feeAmount,
    @NotNull PaymentMethod paymentMethod,
    @Size(max = 2000) String note
  ) {}

  @Schema(
    requiredProperties = {
      "id",
      "recordNo",
      "recordDate",
      "recordType",
      "category",
      "title",
      "revenueAmount",
      "costAmount",
      "feeAmount",
      "netProfit",
      "paymentMethod",
      "createdAt",
      "updatedAt",
    }
  )
  public record FinanceRecordView(
    long id,
    String recordNo,
    LocalDate recordDate,
    RecordType recordType,
    FinanceCategory category,
    String title,
    @Schema(nullable = true) String productSlug,
    @Schema(nullable = true) String customerContact,
    BigDecimal revenueAmount,
    BigDecimal costAmount,
    BigDecimal feeAmount,
    BigDecimal netProfit,
    PaymentMethod paymentMethod,
    @Schema(nullable = true) String note,
    Instant createdAt,
    Instant updatedAt
  ) {}

  @Schema(requiredProperties = { "items", "total", "page", "size" })
  public record FinanceRecordPage(
    List<FinanceRecordView> items,
    long total,
    int page,
    int size
  ) {}

  @Schema(
    requiredProperties = {
      "orderCount",
      "revenue",
      "cost",
      "fee",
      "refund",
      "expense",
      "netProfit",
      "marginRate",
    }
  )
  public record FinancePeriodTotals(
    long orderCount,
    BigDecimal revenue,
    BigDecimal cost,
    BigDecimal fee,
    BigDecimal refund,
    BigDecimal expense,
    BigDecimal netProfit,
    BigDecimal marginRate
  ) {}

  @Schema(
    requiredProperties = {
      "month",
      "orderCount",
      "revenue",
      "cost",
      "fee",
      "refund",
      "expense",
      "netProfit",
      "marginRate",
    }
  )
  public record MonthlyFinanceRow(
    String month,
    long orderCount,
    BigDecimal revenue,
    BigDecimal cost,
    BigDecimal fee,
    BigDecimal refund,
    BigDecimal expense,
    BigDecimal netProfit,
    BigDecimal marginRate
  ) {}

  @Schema(requiredProperties = { "category", "count", "revenue", "netProfit" })
  public record CategoryFinanceRow(
    FinanceCategory category,
    long count,
    BigDecimal revenue,
    BigDecimal netProfit
  ) {}

  @Schema(
    requiredProperties = {
      "currentMonth",
      "allTime",
      "monthlyReport",
      "byCategory",
    }
  )
  public record FinanceSummary(
    FinancePeriodTotals currentMonth,
    FinancePeriodTotals allTime,
    List<MonthlyFinanceRow> monthlyReport,
    List<CategoryFinanceRow> byCategory
  ) {}

  @Schema(requiredProperties = { "productId", "slug", "title", "category" })
  public record FinanceProductPreset(
    long productId,
    String slug,
    String title,
    FinanceCategory category,
    @Schema(nullable = true) BigDecimal displayPrice,
    @Schema(nullable = true) BigDecimal referenceCost
  ) {}
}

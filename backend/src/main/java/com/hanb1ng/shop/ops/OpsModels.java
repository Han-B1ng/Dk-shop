package com.hanb1ng.shop.ops;

import com.hanb1ng.shop.supplier.SupplierSyncService.SupplierStatus;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;

public final class OpsModels {

  private OpsModels() {}

  public enum ServiceRequestStatus {
    PENDING,
    QUOTED,
    IN_PROGRESS,
    DELIVERED,
    CLOSED,
  }

  public record CreateServiceRequestInput(
    @Size(max = 120) String productSlug,
    @NotBlank @Size(max = 120) String serviceTitle,
    @NotBlank @Size(max = 160) String contactInfo,
    @Schema(nullable = true, deprecated = true) @Size(max = 80) String budgetRange,
    @Schema(nullable = true, deprecated = true) @Size(max = 80) String expectedTimeline,
    @NotBlank @Size(min = 6, max = 4000) String detail
  ) {}

  @Schema(requiredProperties = { "requestNo", "status", "createdAt" })
  public record CreateServiceRequestResponse(
    String requestNo,
    ServiceRequestStatus status,
    Instant createdAt
  ) {}

  @Schema(
    requiredProperties = {
      "requestNo",
      "serviceTitle",
      "contactMasked",
      "detail",
      "status",
      "createdAt",
      "updatedAt",
    }
  )
  public record PublicServiceRequestView(
    String requestNo,
    @Schema(nullable = true) String productSlug,
    String serviceTitle,
    String contactMasked,
    String detail,
    ServiceRequestStatus status,
    @Schema(nullable = true) String adminReply,
    Instant createdAt,
    Instant updatedAt
  ) {}

  @Schema(
    requiredProperties = {
      "id",
      "requestNo",
      "serviceTitle",
      "contactInfo",
      "detail",
      "status",
      "createdAt",
      "updatedAt",
    }
  )
  public record AdminServiceRequestView(
    long id,
    String requestNo,
    @Schema(nullable = true) Long userId,
    @Schema(nullable = true) String username,
    @Schema(nullable = true) String productSlug,
    String serviceTitle,
    String contactInfo,
    String detail,
    ServiceRequestStatus status,
    @Schema(nullable = true) String adminReply,
    @Schema(nullable = true) String internalNote,
    Instant createdAt,
    Instant updatedAt
  ) {}

  @Schema(requiredProperties = { "items", "total", "page", "size" })
  public record AdminServiceRequestPage(
    List<AdminServiceRequestView> items,
    long total,
    int page,
    int size
  ) {}

  public record UpdateServiceRequestInput(
    @NotNull ServiceRequestStatus status,
    @Size(max = 4000) String adminReply,
    @Size(max = 4000) String internalNote
  ) {}

  @Schema(requiredProperties = { "total", "selfServices", "aiGoods", "recharge" })
  public record PublishedProductStats(
    long total,
    long selfServices,
    long aiGoods,
    long recharge
  ) {}

  @Schema(requiredProperties = { "id", "slug", "title", "basePrice", "displayPrice" })
  public record InvertedProduct(
    long id,
    String slug,
    String title,
    BigDecimal basePrice,
    BigDecimal displayPrice
  ) {}

  @Schema(
    requiredProperties = {
      "emailConfigured",
      "webhookConfigured",
      "deepSeekEnabled",
      "deepSeekModel",
      "scheduledSyncEnabled",
    }
  )
  public record OpsStatus(
    boolean emailConfigured,
    boolean webhookConfigured,
    boolean deepSeekEnabled,
    String deepSeekModel,
    boolean scheduledSyncEnabled
  ) {}

  @Schema(
    requiredProperties = {
      "publishedProducts",
      "pendingTickets",
      "pendingServiceRequests",
      "humanSupportSessions",
      "invertedProducts",
      "outOfStockSupplierProducts",
      "supplierStatus",
      "opsStatus",
      "todayPv",
      "todayUv",
      "monthRevenue",
      "monthNetProfit",
    }
  )
  public record DashboardSummary(
    PublishedProductStats publishedProducts,
    long pendingTickets,
    long pendingServiceRequests,
    long humanSupportSessions,
    List<InvertedProduct> invertedProducts,
    long outOfStockSupplierProducts,
    SupplierStatus supplierStatus,
    OpsStatus opsStatus,
    long todayPv,
    long todayUv,
    BigDecimal monthRevenue,
    BigDecimal monthNetProfit
  ) {}

  @Schema(requiredProperties = { "emailConfigured", "webhookConfigured", "dispatched", "sentAt" })
  public record NotifyTestResult(
    boolean emailConfigured,
    boolean webhookConfigured,
    boolean dispatched,
    Instant sentAt
  ) {}
}

package com.hanb1ng.shop.procurement;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Digits;
import java.math.BigDecimal;
import java.time.Instant;

public final class ProcurementModels {

  public enum ProcurementStatus {
    PENDING,
    QUOTED,
    CIRCUIT_BROKEN,
    SUBMITTED,
    UNKNOWN_TIMEOUT,
    DELIVERED,
    FAILED,
    MANUAL_FALLBACK,
  }

  public record ProcurementConfigView(
    boolean enabled,
    boolean dryRun,
    boolean merchantConfigured,
    BigDecimal defaultMinProfitAmount,
    int maxQueryAttempts,
    long queryRetryIntervalSeconds,
    long whitelistedProductCount
  ) {}

  public record SupplierProductPolicyView(
    long productId,
    String productSlug,
    String rawName,
    String externalId,
    boolean remoteActive,
    boolean autoProcureEnabled,
    @Schema(nullable = true) BigDecimal minProfitAmount
  ) {}

  public record UpdateProductPolicyInput(
    boolean autoProcureEnabled,
    @DecimalMin("0") @Digits(integer = 10, fraction = 2) BigDecimal minProfitAmount
  ) {}

  public record ProcurementOrderView(
    String requestNo,
    String orderNo,
    String supplierCode,
    String externalProductId,
    int quantity,
    BigDecimal saleAmount,
    @Schema(nullable = true) BigDecimal quotedCost,
    @Schema(nullable = true) BigDecimal minProfitRequired,
    ProcurementStatus status,
    @Schema(nullable = true) String supplierOrderNo,
    @Schema(nullable = true) String failureReason,
    int queryAttempts,
    @Schema(nullable = true) Instant nextQueryAt,
    Instant createdAt,
    Instant updatedAt
  ) {}
}

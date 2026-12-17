package com.hanb1ng.shop.pricing;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.Valid;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;

public class PricingModels {

  public enum DefaultMarkupMode {
    FIXED_MARKUP,
    PERCENT_MARKUP,
  }

  public enum PriceRuleMode {
    INHERIT,
    FIXED_PRICE,
    FIXED_MARKUP,
    PERCENT_MARKUP,
  }

  @Schema(requiredProperties = { "defaultMode", "defaultValue", "minMarkup", "updatedAt" })
  public record PricingSettings(
    DefaultMarkupMode defaultMode,
    BigDecimal defaultValue,
    BigDecimal minMarkup,
    Instant updatedAt
  ) {}

  @Schema(requiredProperties = { "defaultMode", "defaultValue" })
  public record PricingSettingsInput(
    @NotNull DefaultMarkupMode defaultMode,
    @NotNull @DecimalMin("0") @Digits(integer = 10, fraction = 2) BigDecimal defaultValue,
    @DecimalMin("0") @Digits(integer = 10, fraction = 2) BigDecimal minMarkup
  ) {}

  @Schema(requiredProperties = { "settings", "recalculatedProducts", "recalculatedSkus" })
  public record PricingSettingsUpdateResult(
    PricingSettings settings,
    int recalculatedProducts,
    int recalculatedSkus
  ) {}

  @Schema(
    requiredProperties = {
      "id",
      "name",
      "basePrice",
      "ruleMode",
      "ruleValue",
      "displayPrice",
      "costInverted",
    }
  )
  public record SkuPricingView(
    long id,
    String name,
    BigDecimal basePrice,
    PriceRuleMode ruleMode,
    @Schema(nullable = true) BigDecimal ruleValue,
    BigDecimal displayPrice,
    boolean costInverted
  ) {}

  @Schema(
    requiredProperties = {
      "productId",
      "slug",
      "title",
      "status",
      "featured",
      "referencePrice",
      "ruleMode",
      "ruleValue",
      "estimatedDisplayPrice",
      "costInverted",
      "skus",
    }
  )
  public record ProductPricingView(
    long productId,
    String slug,
    String title,
    String status,
    boolean featured,
    BigDecimal referencePrice,
    PriceRuleMode ruleMode,
    @Schema(nullable = true) BigDecimal ruleValue,
    BigDecimal estimatedDisplayPrice,
    boolean costInverted,
    List<SkuPricingView> skus
  ) {}

  @Schema(requiredProperties = { "id", "ruleMode" })
  public record SkuRuleInput(
    @Positive long id,
    @NotNull PriceRuleMode ruleMode,
    @DecimalMin("0") @Digits(integer = 10, fraction = 2) BigDecimal ruleValue
  ) {}

  @Schema(requiredProperties = { "ruleMode", "skus" })
  public record ProductPricingInput(
    @NotNull PriceRuleMode ruleMode,
    @DecimalMin("0") @Digits(integer = 10, fraction = 2) BigDecimal ruleValue,
    @NotNull List<@NotNull @Valid SkuRuleInput> skus
  ) {}
}

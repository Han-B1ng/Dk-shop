package com.hanb1ng.shop.pricing;

import com.hanb1ng.shop.pricing.PricingModels.DefaultMarkupMode;
import com.hanb1ng.shop.pricing.PricingModels.PriceRuleMode;
import com.hanb1ng.shop.pricing.PricingModels.PricingSettings;
import java.math.BigDecimal;
import java.math.RoundingMode;

public final class PricingCalculator {

  private static final BigDecimal HUNDRED = new BigDecimal("100");
  private static final BigDecimal ZERO = BigDecimal.ZERO.setScale(2, RoundingMode.HALF_UP);

  private PricingCalculator() {}

  public static BigDecimal calculate(
    BigDecimal basePrice,
    PriceRuleMode skuMode,
    BigDecimal skuValue,
    PriceRuleMode productMode,
    BigDecimal productValue,
    PricingSettings settings
  ) {
    BigDecimal safeBase = basePrice == null ? ZERO : basePrice.max(BigDecimal.ZERO);
    PriceRuleMode effectiveSkuMode = skuMode == null ? PriceRuleMode.INHERIT : skuMode;
    PriceRuleMode effectiveProductMode = productMode == null ? PriceRuleMode.INHERIT : productMode;

    if (effectiveSkuMode != PriceRuleMode.INHERIT) {
      return applyRule(safeBase, effectiveSkuMode, skuValue);
    }
    if (effectiveProductMode != PriceRuleMode.INHERIT) {
      return applyRule(safeBase, effectiveProductMode, productValue);
    }
    return applyGlobal(safeBase, settings);
  }

  public static BigDecimal calculateProductEstimate(
    BigDecimal referencePrice,
    PriceRuleMode productMode,
    BigDecimal productValue,
    PricingSettings settings
  ) {
    return calculate(referencePrice, PriceRuleMode.INHERIT, null, productMode, productValue, settings);
  }

  public static boolean isCostInverted(BigDecimal basePrice, BigDecimal displayPrice) {
    if (basePrice == null || displayPrice == null) return false;
    return displayPrice.compareTo(basePrice) < 0;
  }

  private static BigDecimal applyRule(BigDecimal basePrice, PriceRuleMode mode, BigDecimal value) {
    BigDecimal safeVal = value == null ? BigDecimal.ZERO : value.max(BigDecimal.ZERO);
    BigDecimal result = switch (mode) {
      case FIXED_PRICE -> safeVal;
      case FIXED_MARKUP -> basePrice.add(safeVal);
      case PERCENT_MARKUP -> {
        BigDecimal markup = basePrice.multiply(safeVal).divide(HUNDRED, 4, RoundingMode.HALF_UP);
        yield basePrice.add(markup);
      }
      case INHERIT -> basePrice;
    };
    return result.max(BigDecimal.ZERO).setScale(2, RoundingMode.HALF_UP);
  }

  private static BigDecimal applyGlobal(BigDecimal basePrice, PricingSettings settings) {
    DefaultMarkupMode mode = settings == null || settings.defaultMode() == null
      ? DefaultMarkupMode.FIXED_MARKUP
      : settings.defaultMode();
    BigDecimal defaultValue = settings == null || settings.defaultValue() == null
      ? new BigDecimal("10.00")
      : settings.defaultValue().max(BigDecimal.ZERO);
    BigDecimal minMarkup = settings == null || settings.minMarkup() == null
      ? BigDecimal.ZERO
      : settings.minMarkup().max(BigDecimal.ZERO);

    BigDecimal markup = switch (mode) {
      case FIXED_MARKUP -> defaultValue;
      case PERCENT_MARKUP -> basePrice.multiply(defaultValue).divide(HUNDRED, 4, RoundingMode.HALF_UP);
    };
    if (minMarkup.compareTo(BigDecimal.ZERO) > 0 && markup.compareTo(minMarkup) < 0) {
      markup = minMarkup;
    }
    return basePrice.add(markup).max(BigDecimal.ZERO).setScale(2, RoundingMode.HALF_UP);
  }
}

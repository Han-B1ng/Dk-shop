package com.hanb1ng.shop.pricing;

import static java.util.stream.Collectors.groupingBy;

import com.hanb1ng.shop.pricing.PricingMapper.ProductPricingRow;
import com.hanb1ng.shop.pricing.PricingMapper.SkuPricingRow;
import com.hanb1ng.shop.pricing.PricingModels.*;
import com.hanb1ng.shop.product.CatalogCache;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

@Service
public class PricingService {

  private final PricingMapper db;
  private final CatalogCache cache;

  public PricingService(PricingMapper db, CatalogCache cache) {
    this.db = db;
    this.cache = cache;
  }

  public PricingSettings getSettings() {
    PricingSettings settings = db.findSettings();
    if (settings == null) {
      return new PricingSettings(
        DefaultMarkupMode.FIXED_MARKUP,
        new BigDecimal("10.00"),
        BigDecimal.ZERO.setScale(2, RoundingMode.HALF_UP),
        Instant.now()
      );
    }
    return settings;
  }

  @Transactional
  public PricingSettingsUpdateResult updateSettings(PricingSettingsInput input) {
    BigDecimal defaultValue = input.defaultValue().setScale(2, RoundingMode.HALF_UP);
    BigDecimal minMarkup = input.minMarkup() == null
      ? BigDecimal.ZERO.setScale(2, RoundingMode.HALF_UP)
      : input.minMarkup().setScale(2, RoundingMode.HALF_UP);
    Instant now = Instant.now();
    db.updateSettings(input.defaultMode(), defaultValue, minMarkup, now);
    PricingSettings updated = getSettings();

    List<ProductPricingRow> products = db.listSupplierProducts("");
    int recalculatedProducts = 0;
    int recalculatedSkus = 0;
    for (ProductPricingRow product : products) {
      db.lockSupplierProduct(product.productId());
      int skusUpdated = recalculateProductSkus(product, updated);
      if (skusUpdated > 0) {
        recalculatedProducts++;
        recalculatedSkus += skusUpdated;
      }
    }
    cache.evictAll();
    return new PricingSettingsUpdateResult(updated, recalculatedProducts, recalculatedSkus);
  }

  public List<ProductPricingView> listProductPricing(String q) {
    PricingSettings settings = getSettings();
    String query = q == null ? "" : q.trim();
    List<ProductPricingRow> products = db.listSupplierProducts(query);
    if (products.isEmpty()) return List.of();

    List<Long> ids = products.stream().map(ProductPricingRow::productId).toList();
    Map<Long, List<SkuPricingRow>> skusByProduct = db
      .findSkusByProductIds(ids)
      .stream()
      .collect(groupingBy(SkuPricingRow::productId));

    List<ProductPricingView> result = new ArrayList<>(products.size());
    for (ProductPricingRow p : products) {
      result.add(toView(p, skusByProduct.getOrDefault(p.productId(), List.of()), settings));
    }
    return result;
  }

  public ProductPricingView getProductPricing(long productId) {
    ProductPricingRow product = db.findSupplierProduct(productId);
    if (product == null) {
      throw new ResponseStatusException(HttpStatus.NOT_FOUND, "供应商商品不存在");
    }
    PricingSettings settings = getSettings();
    return toView(product, db.findSkusByProductId(productId), settings);
  }

  @Transactional
  public ProductPricingView updateProductPricing(long productId, ProductPricingInput input) {
    validateRule(input.ruleMode(), input.ruleValue(), "商品级规则");
    for (SkuRuleInput skuInput : input.skus()) {
      validateRule(skuInput.ruleMode(), skuInput.ruleValue(), "SKU 规则");
    }

    if (db.lockSupplierProduct(productId) == null) {
      throw new ResponseStatusException(HttpStatus.NOT_FOUND, "供应商商品不存在");
    }

    BigDecimal productValue = input.ruleMode() == PriceRuleMode.INHERIT
      ? null
      : input.ruleValue().setScale(2, RoundingMode.HALF_UP);
    db.updateProductRule(productId, input.ruleMode(), productValue);

    Map<Long, SkuRuleInput> skuInputs = new HashMap<>();
    for (SkuRuleInput s : input.skus()) {
      skuInputs.put(s.id(), s);
    }

    List<SkuPricingRow> existingSkus = db.findSkusByProductId(productId);
    for (SkuPricingRow sku : existingSkus) {
      SkuRuleInput skuInput = skuInputs.get(sku.id());
      if (skuInput != null) {
        BigDecimal skuValue = skuInput.ruleMode() == PriceRuleMode.INHERIT
          ? null
          : skuInput.ruleValue().setScale(2, RoundingMode.HALF_UP);
        db.updateSkuRule(productId, sku.id(), skuInput.ruleMode(), skuValue);
      }
    }

    PricingSettings settings = getSettings();
    ProductPricingRow refreshed = db.findSupplierProduct(productId);
    recalculateProductSkus(refreshed, settings);
    cache.evictAll();
    return toView(refreshed, db.findSkusByProductId(productId), settings);
  }

  @Transactional
  public ProductPricingView resetProductPricing(long productId) {
    if (db.lockSupplierProduct(productId) == null) {
      throw new ResponseStatusException(HttpStatus.NOT_FOUND, "供应商商品不存在");
    }
    db.updateProductRule(productId, PriceRuleMode.INHERIT, null);
    db.resetSkuRules(productId);
    PricingSettings settings = getSettings();
    ProductPricingRow refreshed = db.findSupplierProduct(productId);
    recalculateProductSkus(refreshed, settings);
    cache.evictAll();
    return toView(refreshed, db.findSkusByProductId(productId), settings);
  }

  @Transactional
  public void syncSupplierReferencePrice(long productId, BigDecimal latestReferencePrice) {
    BigDecimal safeBase = latestReferencePrice == null
      ? BigDecimal.ZERO.setScale(2, RoundingMode.HALF_UP)
      : latestReferencePrice.max(BigDecimal.ZERO).setScale(2, RoundingMode.HALF_UP);
    db.updateDefaultSkuBasePrice(productId, safeBase);
    db.fillNullSkuBasePrice(productId, safeBase);
    ProductPricingRow product = db.findSupplierProduct(productId);
    if (product != null) {
      recalculateProductSkus(product, getSettings());
    }
    cache.evictAll();
  }

  public BigDecimal calculateInitialDisplayPrice(
    BigDecimal basePrice,
    PriceRuleMode productMode,
    BigDecimal productValue
  ) {
    return PricingCalculator.calculate(
      basePrice,
      PriceRuleMode.INHERIT,
      null,
      productMode,
      productValue,
      getSettings()
    );
  }

  public boolean hasCostInversion(long productId) {
    return db.hasCostInversion(productId);
  }

  private int recalculateProductSkus(ProductPricingRow product, PricingSettings settings) {
    List<SkuPricingRow> skus = db.findSkusByProductId(product.productId());
    int updated = 0;
    for (SkuPricingRow sku : skus) {
      BigDecimal base = sku.basePrice() != null ? sku.basePrice() : product.referencePrice();
      BigDecimal display = PricingCalculator.calculate(
        base,
        sku.priceRuleMode(),
        sku.priceRuleValue(),
        product.priceRuleMode(),
        product.priceRuleValue(),
        settings
      );
      if (sku.price() == null || sku.price().compareTo(display) != 0) {
        db.updateSkuPrice(sku.id(), display);
        updated++;
      }
    }
    return updated;
  }

  private ProductPricingView toView(
    ProductPricingRow p,
    List<SkuPricingRow> skus,
    PricingSettings settings
  ) {
    BigDecimal ref = p.referencePrice() == null
      ? BigDecimal.ZERO.setScale(2, RoundingMode.HALF_UP)
      : p.referencePrice().setScale(2, RoundingMode.HALF_UP);
    BigDecimal estimated = PricingCalculator.calculateProductEstimate(
      ref,
      p.priceRuleMode(),
      p.priceRuleValue(),
      settings
    );
    boolean productInverted = PricingCalculator.isCostInverted(ref, estimated);
    List<SkuPricingView> skuViews = skus
      .stream()
      .map(s -> {
        BigDecimal base = s.basePrice() != null ? s.basePrice().setScale(2, RoundingMode.HALF_UP) : ref;
        BigDecimal display = PricingCalculator.calculate(
          base,
          s.priceRuleMode(),
          s.priceRuleValue(),
          p.priceRuleMode(),
          p.priceRuleValue(),
          settings
        );
        return new SkuPricingView(
          s.id(),
          s.name(),
          base,
          s.priceRuleMode(),
          s.priceRuleValue(),
          display,
          PricingCalculator.isCostInverted(base, display)
        );
      })
      .toList();
    boolean anyInverted = productInverted || skuViews.stream().anyMatch(SkuPricingView::costInverted);
    return new ProductPricingView(
      p.productId(),
      p.slug(),
      p.title(),
      p.status(),
      p.featured(),
      ref,
      p.priceRuleMode(),
      p.priceRuleValue(),
      estimated,
      anyInverted,
      skuViews
    );
  }

  private static void validateRule(PriceRuleMode mode, BigDecimal value, String label) {
    if (mode != PriceRuleMode.INHERIT && value == null) {
      throw new ResponseStatusException(HttpStatus.BAD_REQUEST, label + "需要填写有效数值");
    }
    if (value != null && value.compareTo(BigDecimal.ZERO) < 0) {
      throw new ResponseStatusException(HttpStatus.BAD_REQUEST, label + "数值不能为负数");
    }
  }
}

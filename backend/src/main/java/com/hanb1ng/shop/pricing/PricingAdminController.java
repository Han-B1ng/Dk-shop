package com.hanb1ng.shop.pricing;

import com.hanb1ng.shop.pricing.PricingModels.*;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Size;
import java.util.List;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/v1/admin/pricing")
public class PricingAdminController {

  private final PricingService pricing;

  public PricingAdminController(PricingService pricing) {
    this.pricing = pricing;
  }

  @GetMapping("/settings")
  public PricingSettings settings() {
    return pricing.getSettings();
  }

  @PutMapping("/settings")
  public PricingSettingsUpdateResult updateSettings(@Valid @RequestBody PricingSettingsInput input) {
    return pricing.updateSettings(input);
  }

  @GetMapping("/products")
  public List<ProductPricingView> products(@RequestParam(defaultValue = "") @Size(max = 120) String q) {
    return pricing.listProductPricing(q);
  }

  @GetMapping("/products/{id}")
  public ProductPricingView product(@PathVariable long id) {
    return pricing.getProductPricing(id);
  }

  @PutMapping("/products/{id}")
  public ProductPricingView updateProduct(
    @PathVariable long id,
    @Valid @RequestBody ProductPricingInput input
  ) {
    return pricing.updateProductPricing(id, input);
  }

  @PostMapping("/products/{id}/reset")
  public ProductPricingView resetProduct(@PathVariable long id) {
    return pricing.resetProductPricing(id);
  }
}

package com.hanb1ng.shop.order;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
class OrderAvailability {

  private final boolean enabled;

  OrderAvailability(@Value("${shop.orders.enabled:false}") boolean enabled) {
    this.enabled = enabled;
  }

  @GetMapping("/api/v1/site/simulated-orders")
  boolean simulatedOrdersEnabled() {
    return enabled;
  }
}

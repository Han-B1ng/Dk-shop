package com.hanb1ng.shop.order;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.env.Environment;
import org.springframework.core.env.Profiles;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
class OrderAvailability {

  private final boolean enabled;

  OrderAvailability(@Value("${shop.orders.enabled:false}") boolean enabled, Environment environment) {
    this.enabled = enabled && !environment.acceptsProfiles(Profiles.of("prod"));
  }

  @GetMapping("/api/v1/site/simulated-orders")
  boolean simulatedOrdersEnabled() {
    return enabled;
  }
}

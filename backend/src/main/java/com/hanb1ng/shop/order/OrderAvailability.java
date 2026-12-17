package com.hanb1ng.shop.order;

import java.time.Duration;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.env.Environment;
import org.springframework.core.env.Profiles;
import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
class OrderAvailability {

  private static final CacheControl CACHE = CacheControl.maxAge(Duration.ofMinutes(5)).cachePublic();

  private final boolean enabled;

  OrderAvailability(@Value("${shop.orders.enabled:false}") boolean enabled, Environment environment) {
    this.enabled = enabled && !environment.acceptsProfiles(Profiles.of("prod"));
  }

  @GetMapping("/api/v1/site/simulated-orders")
  ResponseEntity<Boolean> simulatedOrdersEnabled() {
    return ResponseEntity.ok().cacheControl(CACHE).body(enabled);
  }
}

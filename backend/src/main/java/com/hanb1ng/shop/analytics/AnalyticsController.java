package com.hanb1ng.shop.analytics;

import static com.hanb1ng.shop.analytics.AnalyticsModels.*;

import jakarta.servlet.http.HttpServletRequest;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

@RestController
public class AnalyticsController {

  private final AnalyticsService analytics;

  AnalyticsController(AnalyticsService analytics) {
    this.analytics = analytics;
  }

  @PostMapping("/api/v1/analytics/event")
  public ResponseEntity<Void> track(
    @RequestBody(required = false) TrackEventInput input,
    HttpServletRequest request
  ) {
    try {
      String xff = request.getHeader("X-Forwarded-For");
      String clientIp = (xff != null && !xff.isBlank())
        ? xff
        : (request.getHeader("X-Real-IP") != null ? request.getHeader("X-Real-IP") : request.getRemoteAddr());
      String ua = request.getHeader("User-Agent");
      analytics.recordEvent(input, clientIp, ua);
    } catch (Exception ignored) {
      // Never block or error out storefront visitors for analytics tracking
    }
    return ResponseEntity.noContent().build();
  }

  @GetMapping("/api/v1/admin/analytics/overview")
  public AnalyticsOverview overview(@RequestParam(defaultValue = "7") int days) {
    return analytics.overview(days);
  }
}

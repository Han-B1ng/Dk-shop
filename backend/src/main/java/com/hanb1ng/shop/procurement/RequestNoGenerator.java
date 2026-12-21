package com.hanb1ng.shop.procurement;

import java.time.Instant;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.concurrent.ThreadLocalRandom;
import java.util.concurrent.atomic.AtomicInteger;
import org.springframework.stereotype.Component;

/**
 * Generates strictly 18-digit unique numeric request_no values for Hongyu procurement idempotency.
 * Format: yyMMddHHmmss (12 digits UTC) + 3-digit rolling sequence + 3-digit random = 18 digits.
 */
@Component
public class RequestNoGenerator {

  private static final DateTimeFormatter COMPACT_UTC = DateTimeFormatter.ofPattern("yyMMddHHmmss")
    .withZone(ZoneOffset.UTC);
  private final AtomicInteger seq = new AtomicInteger(ThreadLocalRandom.current().nextInt(1000));

  public String next() {
    String ts = COMPACT_UTC.format(Instant.now());
    int s = Math.floorMod(seq.incrementAndGet(), 1000);
    int r = ThreadLocalRandom.current().nextInt(1000);
    return ts + String.format("%03d%03d", s, r);
  }
}

package com.hanb1ng.shop.auth;

import java.util.Locale;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.env.Environment;
import org.springframework.core.env.Profiles;
import org.springframework.stereotype.Component;

@Component
record AuthSettings(boolean production, boolean emailEnabled, String adminEmail) {
  @Autowired
  AuthSettings(
    Environment environment,
    @Value("${shop.auth.email-enabled:false}") boolean emailEnabled,
    @Value("${shop.auth.admin-email:}") String adminEmail
  ) {
    this(
      environment.acceptsProfiles(Profiles.of("prod")),
      emailEnabled || environment.acceptsProfiles(Profiles.of("prod")),
      normalizeEmail(adminEmail)
    );
  }

  static String normalizeEmail(String email) {
    return email == null || email.isBlank() ? null : email.strip().toLowerCase(Locale.ROOT);
  }

  boolean adminVerificationRequired() {
    return production || (emailEnabled && adminEmail != null);
  }
}

package com.hanb1ng.shop.auth;

import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.env.Environment;
import org.springframework.core.env.Profiles;
import org.springframework.stereotype.Component;

@Component
record AuthSettings(boolean production, boolean emailEnabled, List<String> adminEmails) {
  AuthSettings {
    adminEmails = adminEmails == null ? List.of() : List.copyOf(adminEmails);
  }

  @Autowired
  AuthSettings(
    Environment environment,
    @Value("${shop.auth.email-enabled:false}") boolean emailEnabled,
    @Value("${shop.auth.admin-email:}") String adminEmail
  ) {
    this(
      environment.acceptsProfiles(Profiles.of("prod")),
      emailEnabled || environment.acceptsProfiles(Profiles.of("prod")),
      parseAdminEmails(adminEmail)
    );
  }

  static String normalizeEmail(String email) {
    return email == null || email.isBlank() ? null : email.strip().toLowerCase(Locale.ROOT);
  }

  static List<String> parseAdminEmails(String raw) {
    if (raw == null || raw.isBlank()) return List.of();
    var unique = new LinkedHashSet<String>();
    for (String part : raw.split("[,;]")) {
      String normalized = normalizeEmail(part);
      if (normalized != null) unique.add(normalized);
    }
    return List.copyOf(unique);
  }

  String adminEmail() {
    return adminEmails.isEmpty() ? null : adminEmails.get(0);
  }

  boolean isAdminEmail(String email) {
    String normalized = normalizeEmail(email);
    return normalized != null && adminEmails.contains(normalized);
  }

  boolean adminVerificationRequired() {
    return production || (emailEnabled && !adminEmails.isEmpty());
  }
}

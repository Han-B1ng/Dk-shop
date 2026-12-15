package com.hanb1ng.shop.auth;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

@Component
class AccountSessions {
  private static final String ID = AccountSessions.class.getName() + ".ID";
  private final SessionStore store;

  AccountSessions(SessionStore store) {
    this.store = store;
  }

  static String id(HttpServletRequest request) {
    var session = request.getSession(false);
    return session == null ? null : (String) session.getAttribute(ID);
  }

  static void setId(HttpServletRequest request, String id) {
    var session = request.getSession();
    session.setAttribute(ID, id);
    session.setMaxInactiveInterval(1800);
  }

  OncePerRequestFilter validationFilter() {
    return new OncePerRequestFilter() {
      @Override
      protected void doFilterInternal(
        HttpServletRequest request, HttpServletResponse response, FilterChain chain
      ) throws ServletException, IOException {
        var authentication = SecurityContextHolder.getContext().getAuthentication();
        if (authentication != null && authentication.isAuthenticated()) {
          String id = id(request);
          if (id == null || store.touch(id, authentication.getName()) == 0) {
            var session = request.getSession(false);
            if (session != null) session.invalidate();
            SecurityContextHolder.clearContext();
          }
        }
        chain.doFilter(request, response);
      }
    };
  }

  @Scheduled(initialDelayString = "PT1H", fixedDelayString = "PT1H")
  void clean() {
    store.clearExpired();
  }
}

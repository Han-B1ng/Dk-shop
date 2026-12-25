package com.hanb1ng.shop.auth;

import com.hanb1ng.shop.Errors;
import jakarta.servlet.DispatcherType;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.ApplicationRunner;
import org.springframework.context.annotation.*;
import org.springframework.http.HttpMethod;
import org.springframework.security.authentication.dao.DaoAuthenticationProvider;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.core.userdetails.*;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.web.*;
import org.springframework.security.web.context.HttpSessionSecurityContextRepository;
import org.springframework.security.web.context.SecurityContextHolderFilter;

@Configuration
class Security {

  @Bean
  BCryptPasswordEncoder encoder() {
    return new BCryptPasswordEncoder();
  }

  @Bean
  UserDetailsService users(Accounts db) {
    return name -> {
      var user = db.find(name);
      if (user == null) throw new UsernameNotFoundException("未知用户");
      return User.withUsername(user.username()).password(user.passwordHash()).roles(user.role()).build();
    };
  }

  @Bean
  DaoAuthenticationProvider provider(UserDetailsService users, BCryptPasswordEncoder encoder) {
    var provider = new DaoAuthenticationProvider(users);
    provider.setPasswordEncoder(encoder);
    return provider;
  }

  @Bean
  HttpSessionSecurityContextRepository sessions() {
    return new HttpSessionSecurityContextRepository();
  }

  @Bean
  SecurityFilterChain chain(
    HttpSecurity http,
    HttpSessionSecurityContextRepository sessions, AccountSessions activeSessions, AuthSettings settings
  ) throws Exception {
    return http
      .csrf(c -> c.ignoringRequestMatchers("/api/v1/payments/notify/**", "/api/v1/analytics/event"))
      .securityContext(c -> c.securityContextRepository(sessions))
      .addFilterAfter(activeSessions.validationFilter(), SecurityContextHolderFilter.class)
      .requestCache(c -> c.disable())
      .authorizeHttpRequests(a -> {
        a.dispatcherTypeMatchers(DispatcherType.ASYNC).permitAll();
        if (settings.production()) {
          a.requestMatchers("/swagger-ui/**", "/swagger-ui.html", "/v3/api-docs/**").denyAll();
        }
        a.requestMatchers("/api/v1/admin/**").hasRole("ADMIN")
          .requestMatchers(
            "/api/v1/account/**",
            "/api/v1/favorites/**",
            "/api/v1/auth/logout",
            "/api/v1/orders",
            "/api/v1/orders/**",
            "/api/v1/service-requests/mine",
            "/api/v1/support/tickets",
            "/api/v1/support/tickets/**",
            "/api/v1/support/sessions/*/claim"
          ).authenticated()
          .requestMatchers(
            HttpMethod.GET,
            "/robots.txt",
            "/sitemap.xml",
            "/api/v1/**",
            "/swagger-ui/**",
            "/swagger-ui.html",
            "/v3/api-docs/**"
          )
          .permitAll()
          .requestMatchers(
            HttpMethod.HEAD,
            "/robots.txt",
            "/sitemap.xml",
            "/api/v1/products",
            "/api/v1/products/**",
            "/api/v1/categories",
            "/api/v1/health",
            "/api/v1/site/**"
          )
          .permitAll()
          .requestMatchers(
            HttpMethod.POST,
            "/api/v1/auth/register",
            "/api/v1/auth/login",
            "/api/v1/auth/code",
            "/api/v1/auth/reset",
            "/api/v1/service-requests",
            "/api/v1/support/sessions",
            "/api/v1/support/sessions/*/messages",
            "/api/v1/support/sessions/*/messages/stream",
            "/api/v1/payments/notify/alipay",
            "/api/v1/payments/notify/wechat",
            "/api/v1/analytics/event"
          ).permitAll()
          .anyRequest().denyAll();
      })
      .exceptionHandling(c ->
        c
          .authenticationEntryPoint((r, s, e) -> Errors.write(s, 401, "请先登录"))
          .accessDeniedHandler((r, s, e) -> Errors.write(s, 403, "权限不足或会话已过期"))
      )
      .logout(c -> c.disable())
      .build();
  }

  @Bean
  ApplicationRunner bootstrap(
    Accounts accounts, BCryptPasswordEncoder encoder, @Value("${shop.auth.admin-password:}") String password
  ) {
    return args -> {
      if (!password.isBlank() && accounts.find("admin") == null) {
        if (
          password.length() < 12 || password.getBytes(java.nio.charset.StandardCharsets.UTF_8).length > 72
        ) throw new IllegalStateException("请检查管理员密码长度");
        accounts.create("admin", encoder.encode(password), "ADMIN", null);
      }
    };
  }
}

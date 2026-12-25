package com.hanb1ng.shop.auth;

import static org.hamcrest.Matchers.containsString;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.head;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.hanb1ng.shop.product.PublicCatalogSliceFixtures;
import com.hanb1ng.shop.product.PublicController;
import jakarta.servlet.http.Cookie;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpHeaders;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextImpl;
import org.springframework.security.web.context.HttpSessionSecurityContextRepository;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.mock.web.MockHttpSession;

@WebMvcTest(controllers = { PublicController.class, AuthController.class })
@Import({ Security.class, AccountSessions.class, PublicCatalogSliceFixtures.class })
class PublicCatalogSecurityCacheTest {

  private static final String PUBLIC_CC = "public, max-age=60, s-maxage=60, stale-while-revalidate=300";
  private static final String PRIVATE_CC = "private, no-store";

  @Autowired
  MockMvc http;

  @MockitoBean
  Accounts accounts;

  @MockitoBean
  AccountService accountService;

  @MockitoBean
  SessionStore sessionStore;

  @MockitoBean
  EmailCodes emailCodes;

  @MockitoBean
  AuthSettings authSettings;

  @BeforeEach
  void setup() {
    when(authSettings.production()).thenReturn(false);
    when(authSettings.emailEnabled()).thenReturn(false);
    when(sessionStore.touch(anyString(), anyString())).thenReturn(1);
    when(accounts.find("alice")).thenReturn(new Accounts.Account(1L, "alice", "hash", "USER", "alice@example.com", 0L));
  }

  private MockHttpSession authenticatedSession() {
    MockHttpSession session = new MockHttpSession();
    var auth = new UsernamePasswordAuthenticationToken(
      "alice",
      "N/A",
      List.of(new SimpleGrantedAuthority("ROLE_USER"))
    );
    session.setAttribute(
      HttpSessionSecurityContextRepository.SPRING_SECURITY_CONTEXT_KEY,
      new SecurityContextImpl(auth)
    );
    session.setAttribute(AccountSessions.class.getName() + ".ID", "sid-alice");
    return session;
  }

  @Test
  void publicReadOnlyEndpointsAllowAnonymousHeadAndReturn200() throws Exception {
    for (String path : List.of(
      "/api/v1/products",
      "/api/v1/products/chatgpt-plus",
      "/api/v1/products/shelves",
      "/api/v1/categories",
      "/api/v1/site/config",
      "/api/v1/health"
    )) {
      http.perform(head(path)).andExpect(status().isOk());
    }
  }

  @Test
  void protectedEndpointsStillRejectAnonymousHead() throws Exception {
    http.perform(head("/api/v1/admin/products")).andExpect(status().isUnauthorized());
    http.perform(head("/api/v1/orders")).andExpect(status().isUnauthorized());
  }

  @Test
  void anonymousPublicCatalogGetsEdgeCacheHeaders() throws Exception {
    for (String path : List.of(
      "/api/v1/products",
      "/api/v1/products/chatgpt-plus",
      "/api/v1/products/shelves",
      "/api/v1/categories",
      "/api/v1/site/config"
    )) {
      http
        .perform(get(path))
        .andExpect(status().isOk())
        .andExpect(header().string(HttpHeaders.CACHE_CONTROL, PUBLIC_CC))
        .andExpect(header().string(HttpHeaders.VARY, "Cookie, Accept-Encoding"));

      http
        .perform(head(path))
        .andExpect(status().isOk())
        .andExpect(header().string(HttpHeaders.CACHE_CONTROL, PUBLIC_CC))
        .andExpect(header().string(HttpHeaders.VARY, "Cookie, Accept-Encoding"));
    }
  }

  @Test
  void shopSessionCookieForcesPrivateNoStoreOnPublicCatalog() throws Exception {
    for (String path : List.of(
      "/api/v1/products",
      "/api/v1/products/chatgpt-plus",
      "/api/v1/products/shelves",
      "/api/v1/categories",
      "/api/v1/site/config"
    )) {
      http
        .perform(get(path).cookie(new Cookie("SHOPSESSION", "sid-123")))
        .andExpect(status().isOk())
        .andExpect(header().string(HttpHeaders.CACHE_CONTROL, PRIVATE_CC))
        .andExpect(header().string(HttpHeaders.VARY, "Cookie"));

      http
        .perform(get(path).header(HttpHeaders.COOKIE, "theme=dark; SHOPSESSION=sid-456"))
        .andExpect(status().isOk())
        .andExpect(header().string(HttpHeaders.CACHE_CONTROL, PRIVATE_CC))
        .andExpect(header().string(HttpHeaders.VARY, "Cookie"));
    }
  }

  @Test
  void authenticatedSessionForcesPrivateNoStoreOnPublicCatalog() throws Exception {
    MockHttpSession alice = authenticatedSession();
    http
      .perform(get("/api/v1/products").session(alice))
      .andExpect(status().isOk())
      .andExpect(header().string(HttpHeaders.CACHE_CONTROL, PRIVATE_CC))
      .andExpect(header().string(HttpHeaders.VARY, "Cookie"));

    http
      .perform(get("/api/v1/products/chatgpt-plus").session(alice))
      .andExpect(status().isOk())
      .andExpect(header().string(HttpHeaders.CACHE_CONTROL, PRIVATE_CC))
      .andExpect(header().string(HttpHeaders.VARY, "Cookie"));
  }

  @Test
  void nonCatalogEndpointsKeepSpringSecurityNoStoreHeaders() throws Exception {
    http
      .perform(get("/api/v1/health"))
      .andExpect(status().isOk())
      .andExpect(header().string(HttpHeaders.CACHE_CONTROL, containsString("no-store")));

    http
      .perform(get("/api/v1/auth/me"))
      .andExpect(status().isOk())
      .andExpect(header().string(HttpHeaders.CACHE_CONTROL, containsString("no-store")));
  }
}

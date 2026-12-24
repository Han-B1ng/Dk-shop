package com.hanb1ng.shop.auth;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.nullValue;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.time.Instant;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.autoconfigure.web.ServerProperties;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

@SpringBootTest(properties = {
  "spring.datasource.url=jdbc:postgresql://localhost:${SHOP_DB_PORT:15432}/shop_test",
  "shop.auth.admin-email=m4-admin@example.test, M4-Backup@example.test",
  "shop.auth.admin-password=",
  "shop.auth.email-enabled=false",
  "shop.orders.enabled=true",
  "shop.supplier.sync-on-startup=false"
})
@ActiveProfiles("prod")
@AutoConfigureMockMvc
class EmailAuthApiTest {
  private static final String BASE = "/api/v1";
  private static final String START_PASSWORD = "initial-test-password";
  private static final String NEW_PASSWORD = "updated-test-password";
  private static final String ADMIN_EMAIL = "m4-admin@example.test";
  private static final String BACKUP_ADMIN_EMAIL = "m4-backup@example.test";

  @Autowired MockMvc http;
  @Autowired ObjectMapper json;
  @Autowired JdbcTemplate db;
  @Autowired BCryptPasswordEncoder encoder;
  @Autowired ServerProperties server;
  @MockitoBean EmailCodeDelivery delivery;

  private final String username = "m4_" + UUID.randomUUID().toString().replace("-", "");
  private final String email = username + "@example.test";
  private final String remote = "192.0.2." + (1 + Math.floorMod(username.hashCode(), 254));

  @AfterEach
  void removeFixtures() {
    db.update("delete from users where username in (?,?)", username, username + "_other");
    db.update("delete from auth_email_codes where email in (?,?,?,?)",
      email, "unknown-" + email, ADMIN_EMAIL, BACKUP_ADMIN_EMAIL);
    db.update("delete from auth_code_limits where key in (?,?,?,?,?)",
      "email:" + email, "email:unknown-" + email, "email:" + ADMIN_EMAIL, "email:" + BACKUP_ADMIN_EMAIL, "ip:" + remote);
  }

  @Test
  void productionRequiresEmailAndKeepsCsrfAndPublicProfile() throws Exception {
    http.perform(get(BASE + "/auth/me")).andExpect(status().isOk())
      .andExpect(jsonPath("$.username").value(""))
      .andExpect(jsonPath("$.email").value(nullValue()))
      .andExpect(jsonPath("$.emailAuthEnabled").value(true));
    http.perform(post(BASE + "/auth/code").contentType("application/json")
      .content(json.writeValueAsBytes(Map.of("email", email, "purpose", "REGISTER"))))
      .andExpect(status().isForbidden());
    postJson("/auth/register", Map.of("username", username, "password", START_PASSWORD))
      .andExpect(status().isBadRequest());
    http.perform(get(BASE + "/account/sessions")).andExpect(status().isUnauthorized());
    http.perform(get(BASE + "/v3/api-docs")).andExpect(status().is4xxClientError());
    http.perform(get(BASE + "/swagger-ui/index.html")).andExpect(status().is4xxClientError());
    http.perform(get(BASE + "/site/simulated-orders")).andExpect(status().isOk()).andExpect(content().string("false"));
    assertThat(server.getServlet().getSession().getCookie().getSecure()).isTrue();
    assertThat(server.getServlet().getSession().getCookie().getHttpOnly()).isTrue();
  }

  @Test
  void registrationSessionOwnershipRevocationAndPasswordChange() throws Exception {
    String code = requestCode(email, EmailCodes.Purpose.REGISTER);
    assertThat(db.queryForObject("select octet_length(digest) from auth_email_codes where email=?", Integer.class, email))
      .isEqualTo(32);
    var registration = Map.of("username", username, "email", email.toUpperCase(java.util.Locale.ROOT),
      "password", START_PASSWORD, "code", code);
    postJson("/auth/register", registration).andExpect(status().isCreated());
    postJson("/auth/register", registration).andExpect(status().isBadRequest());

    var first = login(username, START_PASSWORD, "First device");
    var second = login(username, START_PASSWORD, "Second device");
    db.update("insert into users(username,password_hash) values (?,?)", username + "_other", encoder.encode(START_PASSWORD));
    var other = login(username + "_other", START_PASSWORD, "Other device");
    http.perform(get(BASE + "/auth/me").session(first)).andExpect(status().isOk())
      .andExpect(jsonPath("$.email").value(email));
    var listing = http.perform(get(BASE + "/account/sessions").session(first)).andExpect(status().isOk())
      .andExpect(jsonPath("$.length()").value(2))
      .andExpect(jsonPath("$[0].current").value(true))
      .andExpect(jsonPath("$[0].device").value("First device"))
      .andExpect(jsonPath("$[1].current").value(false))
      .andReturn().getResponse();
    var list = json.readTree(listing.getContentAsByteArray());
    Instant.parse(list.get(0).get("lastActiveAt").asText());
    String secondId = list.get(1).get("id").asText();

    write(delete(BASE + "/account/sessions/" + secondId), other, null).andExpect(status().isNoContent());
    http.perform(get(BASE + "/account/sessions").session(second)).andExpect(status().isOk());
    write(delete(BASE + "/account/sessions/" + secondId), first, null).andExpect(status().isNoContent());
    http.perform(get(BASE + "/account/sessions").session(second)).andExpect(status().isUnauthorized());

    var third = login(username, START_PASSWORD, "Third device");
    write(post(BASE + "/account/password"), first, Map.of("currentPassword", START_PASSWORD, "newPassword", NEW_PASSWORD))
      .andExpect(status().isNoContent());
    assertThat(first.isInvalid()).isTrue();
    http.perform(get(BASE + "/account/sessions").session(third)).andExpect(status().isUnauthorized());
    postJson("/auth/login", Map.of("username", username, "password", START_PASSWORD)).andExpect(status().isUnauthorized());
    login(username, NEW_PASSWORD, "After password change");
  }

  @Test
  void resetHidesAccountExistenceAndRevokesAllSessions() throws Exception {
    db.update("insert into users(username,password_hash,email) values (?,?,?)", username, encoder.encode(START_PASSWORD), email);
    var existing = login(username, START_PASSWORD, "Existing device");
    postJson("/auth/code", Map.of("email", "unknown-" + email, "purpose", "RESET")).andExpect(status().isNoContent());
    String code = requestCode(email, EmailCodes.Purpose.RESET);
    verify(delivery, never()).send(eq("unknown-" + email), any(), anyString());
    var reset = Map.of("email", email, "code", code, "newPassword", NEW_PASSWORD);
    postJson("/auth/reset", reset).andExpect(status().isNoContent());
    postJson("/auth/reset", reset).andExpect(status().isBadRequest());
    http.perform(get(BASE + "/account/sessions").session(existing)).andExpect(status().isUnauthorized());
    login(username, NEW_PASSWORD, "After reset");
  }

  @Test
  void cooldownAttemptLimitAndExpiryApplyToCodes() throws Exception {
    String code = requestCode(email, EmailCodes.Purpose.REGISTER);
    postJson("/auth/code", Map.of("email", email, "purpose", "REGISTER")).andExpect(status().isNoContent());
    assertThat(db.queryForObject("select requests from auth_code_limits where key=?", Integer.class, "email:" + email))
      .isOne();
    String wrongCode = code.equals("000000") ? "111111" : "000000";
    for (int attempt = 0; attempt < 5; attempt++) {
      postJson("/auth/register", Map.of("username", username, "email", email, "password", START_PASSWORD, "code", wrongCode))
        .andExpect(status().isBadRequest());
    }
    var registration = Map.of("username", username, "email", email, "password", START_PASSWORD, "code", code);
    postJson("/auth/register", registration).andExpect(status().isBadRequest());
    assertThat(db.queryForObject("select failures from auth_email_codes where email=?", Integer.class, email)).isEqualTo(5);
    db.update("update auth_email_codes set failures=0,expires_at=now()-interval '1 second' where email=?", email);
    postJson("/auth/register", registration).andExpect(status().isBadRequest());
    verify(delivery, times(1)).send(eq(email), eq(EmailCodes.Purpose.REGISTER), anyString());
  }

  @Test
  void productionAdminNeedsBothPasswordAndConfiguredEmailCode() throws Exception {
    db.update("insert into users(username,password_hash,role) values (?,?,'ADMIN')", username, encoder.encode(START_PASSWORD));
    var credentials = Map.of("username", username, "password", START_PASSWORD);
    postJson("/auth/login", credentials).andExpect(status().isForbidden())
      .andExpect(jsonPath("$.message").value("请输入有效的管理员邮箱验证码"));
    postJson("/auth/code", Map.of("email", email, "purpose", "ADMIN_LOGIN")).andExpect(status().isNoContent());
    String code = requestCode(ADMIN_EMAIL, EmailCodes.Purpose.ADMIN_LOGIN);
    verify(delivery, never()).send(eq(email), eq(EmailCodes.Purpose.ADMIN_LOGIN), anyString());
    postJson("/auth/login", Map.of("username", username, "password", NEW_PASSWORD, "code", code))
      .andExpect(status().isUnauthorized());
    var login = Map.of("username", username, "password", START_PASSWORD, "code", code);
    postJson("/auth/login", login).andExpect(status().isOk())
      .andExpect(jsonPath("$.admin").value(true)).andExpect(jsonPath("$.email").value(ADMIN_EMAIL));
    postJson("/auth/login", login).andExpect(status().isForbidden());

    // Backup admin email can also request ADMIN_LOGIN code and sign in, with replay blocked
    String backupCode = requestCode(BACKUP_ADMIN_EMAIL, EmailCodes.Purpose.ADMIN_LOGIN);
    var backupLogin = Map.of("username", username, "password", START_PASSWORD, "code", backupCode);
    postJson("/auth/login", backupLogin).andExpect(status().isOk())
      .andExpect(jsonPath("$.admin").value(true)).andExpect(jsonPath("$.email").value(ADMIN_EMAIL));
    postJson("/auth/login", backupLogin).andExpect(status().isForbidden());

    // Neither admin email can be registered by a normal user
    postJson("/auth/code", Map.of("email", ADMIN_EMAIL, "purpose", "REGISTER")).andExpect(status().isNoContent());
    postJson("/auth/code", Map.of("email", BACKUP_ADMIN_EMAIL, "purpose", "REGISTER")).andExpect(status().isNoContent());
    verify(delivery, never()).send(eq(ADMIN_EMAIL), eq(EmailCodes.Purpose.REGISTER), anyString());
    verify(delivery, never()).send(eq(BACKUP_ADMIN_EMAIL), eq(EmailCodes.Purpose.REGISTER), anyString());
  }

  private String requestCode(String recipient, EmailCodes.Purpose purpose) throws Exception {
    postJson("/auth/code", Map.of("email", recipient, "purpose", purpose.name())).andExpect(status().isNoContent());
    var captured = ArgumentCaptor.forClass(String.class);
    verify(delivery, timeout(3000)).send(eq(recipient), eq(purpose), captured.capture());
    return captured.getValue();
  }

  private MockHttpSession login(String name, String password, String device) throws Exception {
    var result = write(post(BASE + "/auth/login").header("User-Agent", device), new MockHttpSession(),
      Map.of("username", name, "password", password)).andExpect(status().isOk()).andReturn();
    return (MockHttpSession) result.getRequest().getSession(false);
  }

  private ResultActions postJson(String path, Object body) throws Exception {
    return write(post(BASE + path), new MockHttpSession(), body);
  }

  private ResultActions write(MockHttpServletRequestBuilder req, MockHttpSession session, Object body) throws Exception {
    var csrf = http.perform(get(BASE + "/auth/csrf").session(session)).andExpect(status().isOk()).andReturn().getResponse();
    String token = json.readTree(csrf.getContentAsByteArray()).get("token").asText();
    req.session(session).header("X-CSRF-TOKEN", token).with(request -> {
      request.setRemoteAddr(remote);
      return request;
    });
    if (body != null) req.contentType("application/json").content(json.writeValueAsBytes(body));
    return http.perform(req);
  }
}

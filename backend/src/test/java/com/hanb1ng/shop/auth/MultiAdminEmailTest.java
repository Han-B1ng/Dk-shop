package com.hanb1ng.shop.auth;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.timeout;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.hanb1ng.shop.ops.OpsNotifier;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.http.HttpStatus;
import org.springframework.mock.env.MockEnvironment;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.SimpleTransactionStatus;
import org.springframework.web.server.ResponseStatusException;

class MultiAdminEmailTest {
  private static final String PRIMARY_ADMIN = "shop@hanb1ng.com";
  private static final String SECOND_ADMIN = "hanb1ng6206@gmail.com";
  private static final String USER_EMAIL = "customer@example.test";

  private EmailCodeStore store;
  private Accounts accounts;
  private SessionStore sessions;
  private EmailCodeDelivery delivery;
  private EmailCodes emailCodes;
  private AccountService accountService;
  private AuthSettings settings;

  private final Map<String, EmailCodeStore.Challenge> challenges = new ConcurrentHashMap<>();

  @BeforeEach
  void setUp() {
    var env = new MockEnvironment().withProperty("spring.profiles.active", "prod");
    env.setActiveProfiles("prod");
    settings = new AuthSettings(env, false, " Shop@Hanb1ng.com , hanb1ng6206@gmail.com ; shop@hanb1ng.com , ");

    store = mock(EmailCodeStore.class);
    accounts = mock(Accounts.class);
    sessions = mock(SessionStore.class);
    delivery = mock(EmailCodeDelivery.class);

    var txManager = mock(PlatformTransactionManager.class);
    when(txManager.getTransaction(any())).thenReturn(new SimpleTransactionStatus());

    when(store.allow(anyString(), anyInt(), anyInt(), anyInt())).thenReturn(1);
    doAnswer(inv -> {
      String email = inv.getArgument(0);
      EmailCodes.Purpose purpose = inv.getArgument(1);
      byte[] digest = inv.getArgument(2);
      challenges.put(key(email, purpose), new EmailCodeStore.Challenge(digest, 0));
      return null;
    }).when(store).replace(anyString(), any(), any());

    when(store.lock(anyString(), any())).thenAnswer(inv -> challenges.get(key(inv.getArgument(0), inv.getArgument(1))));

    doAnswer(inv -> {
      String k = key(inv.getArgument(0), inv.getArgument(1));
      challenges.computeIfPresent(k, (ignored, c) -> new EmailCodeStore.Challenge(c.digest(), c.failures() + 1));
      return null;
    }).when(store).fail(anyString(), any());

    when(store.consume(anyString(), any())).thenAnswer(inv ->
      challenges.remove(key(inv.getArgument(0), inv.getArgument(1))) != null ? 1 : 0
    );

    when(sessions.create(anyString(), anyLong(), anyLong(), anyString())).thenReturn(1);

    emailCodes = new EmailCodes(store, accounts, settings, delivery, txManager, "");
    accountService = new AccountService(accounts, sessions, emailCodes, settings, new BCryptPasswordEncoder(4));
  }

  @AfterEach
  void tearDown() {
    emailCodes.destroy();
    challenges.clear();
  }

  @Test
  void parsesNormalizesDeduplicatesAndPreservesPrimaryAdminEmail() {
    assertThat(settings.adminEmails()).containsExactly(PRIMARY_ADMIN, SECOND_ADMIN);
    assertThat(settings.adminEmail()).isEqualTo(PRIMARY_ADMIN);
    assertThat(settings.isAdminEmail("SHOP@HANB1NG.COM")).isTrue();
    assertThat(settings.isAdminEmail("  hanb1ng6206@gmail.com  ")).isTrue();
    assertThat(settings.isAdminEmail(USER_EMAIL)).isFalse();
    assertThat(settings.isAdminEmail(" ")).isFalse();
    assertThat(settings.isAdminEmail(null)).isFalse();
    assertThat(settings.adminVerificationRequired()).isTrue();
  }

  @Test
  void bothAdminEmailsCanReceiveLoginCodeAndOpenSessionOnce() {
    var admin = new Accounts.Account(1L, "admin", "hash", "ADMIN", null, 1L);

    String primaryCode = issueAndCapture(PRIMARY_ADMIN, EmailCodes.Purpose.ADMIN_LOGIN);
    String primarySession = accountService.openSession(admin, true, primaryCode, "UnitTest");
    assertThat(primarySession).isNotBlank();
    // Single-use replay prevention
    assertThatThrownBy(() -> accountService.openSession(admin, true, primaryCode, "UnitTest"))
      .isInstanceOf(ResponseStatusException.class)
      .extracting(e -> ((ResponseStatusException) e).getStatusCode())
      .isEqualTo(HttpStatus.FORBIDDEN);

    String secondCode = issueAndCapture(SECOND_ADMIN, EmailCodes.Purpose.ADMIN_LOGIN);
    String secondSession = accountService.openSession(admin, true, secondCode, "UnitTest");
    assertThat(secondSession).isNotBlank();
    // Single-use replay prevention for second admin email
    assertThatThrownBy(() -> accountService.openSession(admin, true, secondCode, "UnitTest"))
      .isInstanceOf(ResponseStatusException.class)
      .extracting(e -> ((ResponseStatusException) e).getStatusCode())
      .isEqualTo(HttpStatus.FORBIDDEN);
  }

  @Test
  void nonAdminEmailSilentlyRejectedForAdminLogin() throws Exception {
    emailCodes.issue(USER_EMAIL, EmailCodes.Purpose.ADMIN_LOGIN, "192.0.2.10");
    // Wait briefly for async worker to finish processing
    Thread.sleep(200);
    verify(delivery, never()).send(eq(USER_EMAIL), eq(EmailCodes.Purpose.ADMIN_LOGIN), anyString());
  }

  @Test
  void bothAdminEmailsCannotRegisterAsNormalUsers() throws Exception {
    emailCodes.issue(PRIMARY_ADMIN, EmailCodes.Purpose.REGISTER, "192.0.2.11");
    emailCodes.issue(SECOND_ADMIN, EmailCodes.Purpose.REGISTER, "192.0.2.12");
    Thread.sleep(200);
    verify(delivery, never()).send(eq(PRIMARY_ADMIN), eq(EmailCodes.Purpose.REGISTER), anyString());
    verify(delivery, never()).send(eq(SECOND_ADMIN), eq(EmailCodes.Purpose.REGISTER), anyString());

    assertThatThrownBy(() -> accountService.register("user1", PRIMARY_ADMIN, "password123", "123456"))
      .isInstanceOf(ResponseStatusException.class)
      .extracting(e -> ((ResponseStatusException) e).getStatusCode())
      .isEqualTo(HttpStatus.BAD_REQUEST);

    assertThatThrownBy(() -> accountService.register("user2", SECOND_ADMIN, "password123", "123456"))
      .isInstanceOf(ResponseStatusException.class)
      .extracting(e -> ((ResponseStatusException) e).getStatusCode())
      .isEqualTo(HttpStatus.BAD_REQUEST);
  }

  @Test
  void opsNotifierUsesOnlyPrimaryAdminEmail() {
    when(delivery.isConfigured()).thenReturn(true);
    var notifier = new OpsNotifier(delivery, " " + PRIMARY_ADMIN + " , " + SECOND_ADMIN + " ", "", new ObjectMapper());
    assertThat(notifier.emailConfigured()).isTrue();
    notifier.sendTestNotification();
    verify(delivery, timeout(2000)).sendPlainText(eq(PRIMARY_ADMIN), anyString(), anyString());
    verify(delivery, never()).sendPlainText(eq(SECOND_ADMIN), anyString(), anyString());
  }

  private String issueAndCapture(String email, EmailCodes.Purpose purpose) {
    emailCodes.issue(email, purpose, "192.0.2.1");
    var captor = ArgumentCaptor.forClass(String.class);
    verify(delivery, timeout(2000)).send(eq(email), eq(purpose), captor.capture());
    return captor.getValue();
  }

  private static String key(String email, EmailCodes.Purpose purpose) {
    return email + "|" + purpose.name();
  }
}

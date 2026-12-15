package com.hanb1ng.shop.auth;

import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.util.HexFormat;
import java.util.Locale;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.DisposableBean;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

@Service
class EmailCodes implements DisposableBean {
  enum Purpose { REGISTER, RESET, ADMIN_LOGIN }

  private static final Logger log = LoggerFactory.getLogger(EmailCodes.class);
  private final SecureRandom random = new SecureRandom();
  private final SecretKeySpec hashKey;
  private final EmailCodeStore store;
  private final Accounts accounts;
  private final AuthSettings settings;
  private final EmailCodeDelivery delivery;
  private final TransactionTemplate transaction;
  private final ThreadPoolExecutor worker = new ThreadPoolExecutor(
    1, 2, 30, TimeUnit.SECONDS, new ArrayBlockingQueue<>(64),
    Thread.ofPlatform().name("email-code-", 0).factory()
  );

  EmailCodes(
    EmailCodeStore store, Accounts accounts, AuthSettings settings, EmailCodeDelivery delivery,
    PlatformTransactionManager manager, @Value("${shop.auth.code-key:}") String key
  ) {
    this.store = store;
    this.accounts = accounts;
    this.settings = settings;
    this.delivery = delivery;
    this.transaction = new TransactionTemplate(manager);
    if (!key.isBlank() && !key.matches("[a-fA-F0-9]{64}")) {
      throw new IllegalArgumentException("验证码密钥必须为 64 位十六进制字符");
    }
    byte[] secret = key.isBlank() ? random.generateSeed(32) : HexFormat.of().parseHex(key);
    hashKey = new SecretKeySpec(secret, "HmacSHA256");
  }

  void issue(String email, Purpose purpose, String remoteAddress) {
    String code = String.format(Locale.ROOT, "%06d", random.nextInt(1_000_000));
    String addressKey = "ip:" + remoteAddress;
    boolean issued = Boolean.TRUE.equals(transaction.execute(status -> {
      if (store.allow(addressKey, 900, 0, 60) == 0) return false;
      if (store.allow("email:" + email, 3600, 60, 5) == 0) return false;
      store.replace(email, purpose, hash(purpose.name(), email, code));
      return true;
    }));
    if (issued) {
      try {
        worker.execute(() -> deliverIfEligible(email, purpose, code));
      } catch (RejectedExecutionException e) {
        log.warn("验证码邮件队列已满");
      }
    }
  }

  private void deliverIfEligible(String email, Purpose purpose, String code) {
    try {
      boolean eligible = switch (purpose) {
        case ADMIN_LOGIN -> email.equals(settings.adminEmail());
        case REGISTER -> !email.equals(settings.adminEmail()) && accounts.findByEmail(email) == null;
        case RESET -> {
          var account = accounts.findByEmail(email);
          yield account != null && account.role().equals("USER");
        }
      };
      if (eligible) delivery.send(email, purpose, code);
    } catch (RuntimeException e) {
      log.warn("验证码邮件处理失败");
    }
  }

  // The caller holds a transaction through verification and the protected database write.
  boolean verify(String email, Purpose purpose, String input) {
    if (email == null || input == null) return false;
    var challenge = store.lock(email, purpose);
    if (challenge == null || challenge.failures() >= 5) return false;
    if (!MessageDigest.isEqual(challenge.digest(), hash(purpose.name(), email, input))) {
      store.fail(email, purpose);
      return false;
    }
    return store.consume(email, purpose) == 1;
  }

  private byte[] hash(String purpose, String email, String code) {
    try {
      var mac = Mac.getInstance("HmacSHA256");
      mac.init(hashKey);
      return mac.doFinal((purpose + "\0" + email + "\0" + code).getBytes(StandardCharsets.UTF_8));
    } catch (GeneralSecurityException e) {
      throw new IllegalStateException("验证码哈希初始化失败", e);
    }
  }

  @Scheduled(initialDelayString = "PT1H", fixedDelayString = "PT1H")
  void clean() {
    store.clearExpired();
    store.clearOldLimits();
  }

  @Override
  public void destroy() {
    worker.shutdownNow();
  }
}

package com.hanb1ng.shop.auth;

import java.nio.charset.StandardCharsets;
import java.util.Locale;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.security.authentication.BadCredentialsException;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

@Service
class AccountService {
  private final Accounts accounts;
  private final SessionStore sessions;
  private final EmailCodes codes;
  private final AuthSettings settings;
  private final BCryptPasswordEncoder encoder;

  AccountService(
    Accounts accounts, SessionStore sessions, EmailCodes codes, AuthSettings settings, BCryptPasswordEncoder encoder
  ) {
    this.accounts = accounts;
    this.sessions = sessions;
    this.codes = codes;
    this.settings = settings;
    this.encoder = encoder;
  }

  @Transactional(noRollbackFor = ResponseStatusException.class)
  public void register(String username, String email, String password, String code) {
    checkPasswordLength(password);
    String name = username.toLowerCase(Locale.ROOT);
    if (name.equals("admin")) throw new ResponseStatusException(HttpStatus.CONFLICT, "用户名已保留");

    if (settings.emailEnabled() || email != null || code != null) {
      if (email == null || code == null) {
        throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "请输入邮箱和验证码");
      }
      if (!codes.verify(email, EmailCodes.Purpose.REGISTER, code) || settings.isAdminEmail(email)) {
        throw invalidCode();
      }
    }
    accounts.create(name, encoder.encode(password), "USER", email);
  }

  @Transactional(noRollbackFor = ResponseStatusException.class)
  public void reset(String email, String code, String password) {
    checkPasswordLength(password);
    var account = accounts.findByEmail(email);
    if (!codes.verify(email, EmailCodes.Purpose.RESET, code) || account == null || !account.role().equals("USER")) {
      throw invalidCode();
    }
    replacePassword(account, password);
  }

  @Transactional
  public void changePassword(String username, String current, String replacement) {
    checkPasswordLength(current);
    checkPasswordLength(replacement);
    var account = accounts.find(username);
    if (account == null || !encoder.matches(current, account.passwordHash())) {
      throw new ResponseStatusException(HttpStatus.FORBIDDEN, "当前密码不正确");
    }
    replacePassword(account, replacement);
  }

  @Transactional(noRollbackFor = ResponseStatusException.class)
  public String openSession(Accounts.Account account, boolean admin, String code, String userAgent) {
    if (admin && settings.adminVerificationRequired()) {
      if (settings.adminEmails().isEmpty()) {
        throw new ResponseStatusException(HttpStatus.FORBIDDEN, "管理员邮箱尚未配置");
      }
      boolean verified = settings.adminEmails().stream()
        .anyMatch(e -> codes.verify(e, EmailCodes.Purpose.ADMIN_LOGIN, code));
      if (!verified) {
        throw new ResponseStatusException(HttpStatus.FORBIDDEN, "请输入有效的管理员邮箱验证码");
      }
    }
    String id = UUID.randomUUID().toString();
    String device = userAgent == null ? "" : userAgent.replaceAll("\\p{Cntrl}", " ").strip();
    if (device.isEmpty()) device = "未知设备";
    if (device.codePointCount(0, device.length()) > 255) device = device.substring(0, device.offsetByCodePoints(0, 255));
    if (sessions.create(id, account.id(), account.authVersion(), device) == 0) {
      throw new BadCredentialsException("请重新登录");
    }
    return id;
  }

  private void replacePassword(Accounts.Account account, String password) {
    if (accounts.changePassword(account.id(), account.authVersion(), encoder.encode(password)) == 0) {
      throw new ResponseStatusException(HttpStatus.CONFLICT, "密码已更新，请重试");
    }
    sessions.revokeAll(account.id(), account.authVersion());
  }

  static void checkPasswordLength(String password) {
    if (password.getBytes(StandardCharsets.UTF_8).length > 72) throw new IllegalArgumentException("密码过长");
  }

  private static ResponseStatusException invalidCode() {
    return new ResponseStatusException(HttpStatus.BAD_REQUEST, "邮箱验证码无效或已过期");
  }
}

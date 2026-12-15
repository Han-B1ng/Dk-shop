package com.hanb1ng.shop.auth;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import java.util.List;
import org.springframework.http.HttpStatus;
import org.springframework.security.authentication.BadCredentialsException;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.authentication.dao.DaoAuthenticationProvider;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.web.authentication.logout.SecurityContextLogoutHandler;
import org.springframework.security.web.context.HttpSessionSecurityContextRepository;
import org.springframework.security.web.csrf.CsrfToken;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/v1")
public class AuthController {
  private static final String USERNAME = "[a-zA-Z0-9_-]{3,48}";
  private static final String EMAIL = "[^\\s\\p{Cntrl}@]+@[^\\s\\p{Cntrl}@]+";
  private static final String CODE = "[0-9]{6}";

  private final Accounts accounts;
  private final AccountService service;
  private final SessionStore devices;
  private final EmailCodes codes;
  private final AuthSettings settings;
  private final DaoAuthenticationProvider provider;
  private final HttpSessionSecurityContextRepository sessions;

  AuthController(
    Accounts accounts, AccountService service, SessionStore devices, EmailCodes codes,
    AuthSettings settings, DaoAuthenticationProvider provider, HttpSessionSecurityContextRepository sessions
  ) {
    this.accounts = accounts;
    this.service = service;
    this.devices = devices;
    this.codes = codes;
    this.settings = settings;
    this.provider = provider;
    this.sessions = sessions;
  }

  public record Login(
    @NotBlank @Pattern(regexp = USERNAME) String username,
    @NotBlank @Size(min = 8, max = 72) String password,
    @Size(max = 64) String code
  ) {
    @Override public String toString() { return "Login[已隐藏]"; }
  }

  public record Registration(
    @NotBlank @Pattern(regexp = USERNAME) String username,
    @Email @Size(max = 254) @Pattern(regexp = EMAIL) String email,
    @NotBlank @Size(min = 8, max = 72) String password,
    @Pattern(regexp = CODE) String code
  ) {
    @Override public String toString() { return "Registration[已隐藏]"; }
  }

  public record CodeRequest(
    @NotBlank @Email @Size(max = 254) @Pattern(regexp = EMAIL) String email,
    @NotNull EmailCodes.Purpose purpose
  ) {}

  public record Reset(
    @NotBlank @Email @Size(max = 254) @Pattern(regexp = EMAIL) String email,
    @NotBlank @Pattern(regexp = CODE) String code,
    @NotBlank @Size(min = 8, max = 72) String newPassword
  ) {
    @Override public String toString() { return "Reset[已隐藏]"; }
  }

  public record PasswordChange(
    @NotBlank @Size(min = 8, max = 72) String currentPassword,
    @NotBlank @Size(min = 8, max = 72) String newPassword
  ) {
    @Override public String toString() { return "PasswordChange[已隐藏]"; }
  }

  public record Profile(String username, boolean admin, String email, boolean emailAuthEnabled) {}
  public record Token(String token) {}

  @GetMapping("/health")
  public String health() {
    return "OK";
  }

  @GetMapping("/auth/csrf")
  public Token csrf(@io.swagger.v3.oas.annotations.Parameter(hidden = true) CsrfToken csrf) {
    return new Token(csrf.getToken());
  }

  @PostMapping("/auth/code")
  @ResponseStatus(HttpStatus.NO_CONTENT)
  public void requestCode(@Valid @RequestBody CodeRequest input, HttpServletRequest request) {
    codes.issue(AuthSettings.normalizeEmail(input.email()), input.purpose(), request.getRemoteAddr());
  }

  @PostMapping("/auth/register")
  @ResponseStatus(HttpStatus.CREATED)
  public void register(@Valid @RequestBody Registration input) {
    service.register(input.username(), AuthSettings.normalizeEmail(input.email()), input.password(), input.code());
  }

  @PostMapping("/auth/login")
  public Profile login(@Valid @RequestBody Login input, HttpServletRequest request, HttpServletResponse response) {
    AccountService.checkPasswordLength(input.password());
    // Read the version before authentication so a concurrent password change cannot create a fresh session.
    var account = accounts.find(input.username());
    var auth = provider.authenticate(
      UsernamePasswordAuthenticationToken.unauthenticated(input.username(), input.password())
    );
    if (account == null) throw new BadCredentialsException("请重新登录");
    String id = service.openSession(account, isAdmin(auth), input.code(), request.getHeader("User-Agent"));

    var previous = SecurityContextHolder.getContext().getAuthentication();
    if (previous != null && AccountSessions.id(request) != null) {
      devices.revoke(previous.getName(), AccountSessions.id(request));
    }
    var session = request.getSession(false);
    if (session != null) session.invalidate();
    AccountSessions.setId(request, id);

    var context = SecurityContextHolder.createEmptyContext();
    context.setAuthentication(auth);
    sessions.saveContext(context, request, response);
    return profile(auth, account);
  }

  @PostMapping("/auth/logout")
  @ResponseStatus(HttpStatus.NO_CONTENT)
  public void logout(HttpServletRequest request, HttpServletResponse response, Authentication auth) {
    devices.revoke(auth.getName(), AccountSessions.id(request));
    new SecurityContextLogoutHandler().logout(request, response, auth);
  }

  @PostMapping("/auth/reset")
  @ResponseStatus(HttpStatus.NO_CONTENT)
  public void reset(
    @Valid @RequestBody Reset input, HttpServletRequest request, HttpServletResponse response, Authentication auth
  ) {
    service.reset(AuthSettings.normalizeEmail(input.email()), input.code(), input.newPassword());
    if (auth != null) {
      var account = accounts.find(auth.getName());
      if (account != null && AuthSettings.normalizeEmail(input.email()).equals(account.email())) {
        new SecurityContextLogoutHandler().logout(request, response, auth);
      }
    }
  }

  @GetMapping("/auth/me")
  public Profile me(Authentication auth) {
    return profile(auth, auth == null ? null : accounts.find(auth.getName()));
  }

  @PostMapping("/account/password")
  @ResponseStatus(HttpStatus.NO_CONTENT)
  public void changePassword(
    @Valid @RequestBody PasswordChange input, HttpServletRequest request, HttpServletResponse response, Authentication auth
  ) {
    service.changePassword(auth.getName(), input.currentPassword(), input.newPassword());
    new SecurityContextLogoutHandler().logout(request, response, auth);
  }

  @GetMapping("/account/sessions")
  public List<SessionStore.Device> sessions(HttpServletRequest request, Authentication auth) {
    return devices.list(auth.getName(), AccountSessions.id(request));
  }

  @DeleteMapping("/account/sessions/{id}")
  @ResponseStatus(HttpStatus.NO_CONTENT)
  public void revokeSession(
    @PathVariable String id, HttpServletRequest request, HttpServletResponse response, Authentication auth
  ) {
    devices.revoke(auth.getName(), id);
    if (id.equals(AccountSessions.id(request))) new SecurityContextLogoutHandler().logout(request, response, auth);
  }

  private Profile profile(Authentication auth, Accounts.Account account) {
    boolean admin = auth != null && isAdmin(auth);
    String email = account == null ? null : admin ? settings.adminEmail() : account.email();
    return new Profile(auth == null ? "" : auth.getName(), admin, email, settings.emailEnabled());
  }

  private static boolean isAdmin(Authentication auth) {
    return auth.getAuthorities().stream().anyMatch(role -> role.getAuthority().equals("ROLE_ADMIN"));
  }
}

package com.hanb1ng.shop.auth;

import jakarta.servlet.http.*;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import java.util.Locale;
import org.springframework.http.HttpStatus;
import org.springframework.security.authentication.*;
import org.springframework.security.authentication.dao.DaoAuthenticationProvider;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.web.context.HttpSessionSecurityContextRepository;
import org.springframework.security.web.csrf.CsrfToken;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

@RestController
@RequestMapping("/api/v1")
public class AuthController {

  private final Accounts accounts;
  private final BCryptPasswordEncoder encoder;
  private final DaoAuthenticationProvider provider;
  private final HttpSessionSecurityContextRepository sessions;

  AuthController(
    Accounts accounts,
    BCryptPasswordEncoder encoder,
    DaoAuthenticationProvider provider,
    HttpSessionSecurityContextRepository sessions
  ) {
    this.accounts = accounts;
    this.encoder = encoder;
    this.provider = provider;
    this.sessions = sessions;
  }

  public record Credentials(
    @NotBlank @Pattern(regexp = "[a-zA-Z0-9_-]{3,48}") String username,
    @NotBlank @Size(min = 8, max = 72) String password
  ) {
    public Credentials {
      if (
        password != null && password.getBytes(java.nio.charset.StandardCharsets.UTF_8).length > 72
      ) throw new IllegalArgumentException();
    }
  }

  public record Profile(String username, boolean admin) {}

  public record Token(String token) {}

  @GetMapping("/health")
  public String health() {
    return "OK";
  }

  @GetMapping("/auth/csrf")
  public Token csrf(@io.swagger.v3.oas.annotations.Parameter(hidden = true) CsrfToken csrf) {
    return new Token(csrf.getToken());
  }

  @PostMapping("/auth/register")
  @ResponseStatus(HttpStatus.CREATED)
  public void register(@Valid @RequestBody Credentials input) {
    String name = input.username().toLowerCase(Locale.ROOT);
    if (name.equals("admin")) throw new ResponseStatusException(HttpStatus.CONFLICT, "用户名已保留");
    accounts.create(name, encoder.encode(input.password()), "USER");
  }

  @PostMapping("/auth/login")
  public Profile login(
    @Valid @RequestBody Credentials input,
    HttpServletRequest request,
    HttpServletResponse response
  ) {
    var auth = provider.authenticate(
      UsernamePasswordAuthenticationToken.unauthenticated(input.username(), input.password())
    );
    if (request.getSession(false) != null) request.getSession().invalidate();
    var context = SecurityContextHolder.createEmptyContext();
    context.setAuthentication(auth);
    sessions.saveContext(context, request, response);
    return me(auth);
  }

  @PostMapping("/auth/logout")
  @ResponseStatus(HttpStatus.NO_CONTENT)
  public void logout(HttpServletRequest request, HttpServletResponse response, Authentication auth) {
    new org.springframework.security.web.authentication.logout.SecurityContextLogoutHandler().logout(
      request,
      response,
      auth
    );
  }

  @GetMapping("/auth/me")
  public Profile me(Authentication a) {
    return a == null
      ? new Profile("", false)
      : new Profile(
          a.getName(),
          a
            .getAuthorities()
            .stream()
            .anyMatch(r -> r.getAuthority().equals("ROLE_ADMIN"))
        );
  }
}

package com.hanb1ng.shop.product;

import static com.hanb1ng.shop.product.Models.*;

import jakarta.servlet.http.Cookie;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.constraints.*;
import java.security.Principal;
import java.util.List;
import org.springframework.http.HttpHeaders;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/v1")
public class PublicController {

  static final String SESSION_COOKIE_NAME = "SHOPSESSION";
  static final String PUBLIC_CACHE_CONTROL = "public, max-age=60, s-maxage=60, stale-while-revalidate=300";
  static final String PRIVATE_CACHE_CONTROL = "private, no-store";
  static final String PUBLIC_VARY = "Cookie, Accept-Encoding";
  static final String PRIVATE_VARY = "Cookie";

  private final Catalog catalog;
  private final CatalogMapper db;
  private final CatalogCache cache;

  PublicController(Catalog catalog, CatalogMapper db, CatalogCache cache) {
    this.catalog = catalog;
    this.db = db;
    this.cache = cache;
  }

  private String name(Principal user) {
    return user == null ? "" : user.getName();
  }

  static boolean hasSessionCookie(HttpServletRequest request) {
    if (request == null) return false;
    Cookie[] cookies = request.getCookies();
    if (cookies != null) {
      for (Cookie cookie : cookies) {
        if (SESSION_COOKIE_NAME.equals(cookie.getName())) {
          return true;
        }
      }
    }
    String rawCookie = request.getHeader(HttpHeaders.COOKIE);
    if (rawCookie != null && !rawCookie.isBlank()) {
      for (String part : rawCookie.split(";")) {
        String trimmed = part.trim();
        int eq = trimmed.indexOf('=');
        String name = eq >= 0 ? trimmed.substring(0, eq).trim() : trimmed;
        if (SESSION_COOKIE_NAME.equals(name)) {
          return true;
        }
      }
    }
    return false;
  }

  private <T> ResponseEntity<T> publicCacheable(Principal user, HttpServletRequest request, T body) {
    boolean personalized = user != null || hasSessionCookie(request);
    return ResponseEntity
      .ok()
      .header(HttpHeaders.CACHE_CONTROL, personalized ? PRIVATE_CACHE_CONTROL : PUBLIC_CACHE_CONTROL)
      .header(HttpHeaders.VARY, personalized ? PRIVATE_VARY : PUBLIC_VARY)
      .body(body);
  }

  @GetMapping("/site/config")
  public ResponseEntity<Site> config(Principal user, HttpServletRequest request) {
    return publicCacheable(user, request, cache.site(db::site));
  }

  @GetMapping("/categories")
  public ResponseEntity<List<Category>> categories(Principal user, HttpServletRequest request) {
    return publicCacheable(user, request, cache.categories(db::categories));
  }

  @GetMapping("/products/shelves")
  public ResponseEntity<ShelvesResponse> shelves(
    Principal user,
    HttpServletRequest request,
    @RequestParam(required = false) FulfillmentTag fulfillment,
    @RequestParam(defaultValue = "true") boolean grouped
  ) {
    return publicCacheable(user, request, catalog.shelves(name(user), fulfillment, grouped));
  }

  @GetMapping("/products")
  public ResponseEntity<Page> products(
    Principal user,
    HttpServletRequest request,
    @RequestParam(defaultValue = "") @Size(max = 120) String category,
    @RequestParam(defaultValue = "") @Size(max = 120) String q,
    @RequestParam(required = false) Delivery delivery,
    @RequestParam(required = false) FulfillmentTag fulfillment,
    @RequestParam(defaultValue = "false") boolean services,
    @RequestParam(defaultValue = "false") boolean featured,
    @RequestParam(defaultValue = "false") boolean grouped,
    @RequestParam(defaultValue = "priority") Sort sort,
    @RequestParam(defaultValue = "1") @Min(1) @Max(1000000) int page,
    @RequestParam(defaultValue = "20") @Min(1) @Max(100) int size
  ) {
    Page body = catalog.list(
      false,
      name(user),
      false,
      category,
      q,
      delivery,
      fulfillment,
      services,
      featured,
      grouped,
      sort,
      page,
      size
    );
    return publicCacheable(user, request, body);
  }

  @GetMapping("/products/{slug}")
  public ResponseEntity<ProductView> detail(
    @PathVariable @Pattern(regexp = SLUG) @Size(max = 120) String slug,
    Principal user,
    HttpServletRequest request
  ) {
    return publicCacheable(user, request, catalog.one(slug, name(user), false));
  }

  @GetMapping("/favorites")
  public Page favorites(
    Principal user,
    @RequestParam(defaultValue = "1") @Min(1) @Max(1000000) int page,
    @RequestParam(defaultValue = "20") @Min(1) @Max(100) int size
  ) {
    return catalog.list(
      false,
      user.getName(),
      true,
      "",
      "",
      null,
      null,
      false,
      false,
      false,
      Sort.latest,
      page,
      size
    );
  }

  @PutMapping("/favorites/{slug}")
  public void favorite(Principal user, @PathVariable String slug) {
    db.favorite(user.getName(), catalog.one(slug, user.getName(), false).id());
  }

  @DeleteMapping("/favorites/{slug}")
  public void unfavorite(Principal user, @PathVariable String slug) {
    db.unfavorite(user.getName(), catalog.one(slug, user.getName(), false).id());
  }
}

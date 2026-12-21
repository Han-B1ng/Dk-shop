package com.hanb1ng.shop.product;

import static com.hanb1ng.shop.product.Models.*;

import jakarta.validation.constraints.*;
import java.security.Principal;
import java.time.Duration;
import java.util.List;
import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/v1")
public class PublicController {

  private static final CacheControl PUBLIC_METADATA_CACHE = CacheControl.maxAge(Duration.ofSeconds(60)).cachePublic();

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

  @GetMapping("/site/config")
  public ResponseEntity<Site> config() {
    return ResponseEntity.ok().cacheControl(PUBLIC_METADATA_CACHE).body(cache.site(db::site));
  }

  @GetMapping("/categories")
  public ResponseEntity<List<Category>> categories() {
    return ResponseEntity.ok().cacheControl(PUBLIC_METADATA_CACHE).body(cache.categories(db::categories));
  }

  @GetMapping("/products/shelves")
  public ShelvesResponse shelves(
    Principal user,
    @RequestParam(required = false) FulfillmentTag fulfillment,
    @RequestParam(defaultValue = "true") boolean grouped
  ) {
    return catalog.shelves(name(user), fulfillment, grouped);
  }

  @GetMapping("/products")
  public Page products(
    Principal user,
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
    return catalog.list(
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
  }

  @GetMapping("/products/{slug}")
  public ProductView detail(
    @PathVariable @Pattern(regexp = SLUG) @Size(max = 120) String slug,
    Principal user
  ) {
    return catalog.one(slug, name(user), false);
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

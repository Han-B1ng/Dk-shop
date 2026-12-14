package com.hanb1ng.shop.product;

import static com.hanb1ng.shop.product.Models.*;

import jakarta.validation.constraints.*;
import java.security.Principal;
import java.util.List;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/v1")
public class PublicController {

  private final Catalog catalog;
  private final CatalogMapper db;

  PublicController(Catalog catalog, CatalogMapper db) {
    this.catalog = catalog;
    this.db = db;
  }

  private String name(Principal user) {
    return user == null ? "" : user.getName();
  }

  @GetMapping("/site/config")
  public Site config() {
    return db.site();
  }

  @GetMapping("/categories")
  public List<Category> categories() {
    return db.categories();
  }

  @GetMapping("/products")
  public Page products(
    Principal user,
    @RequestParam(defaultValue = "") @Size(max = 120) String category,
    @RequestParam(defaultValue = "") @Size(max = 120) String q,
    @RequestParam(required = false) Delivery delivery,
    @RequestParam(defaultValue = "false") boolean services,
    @RequestParam(defaultValue = "false") boolean featured,
    @RequestParam(defaultValue = "latest") Sort sort,
    @RequestParam(defaultValue = "1") @Min(1) @Max(1000000) int page,
    @RequestParam(defaultValue = "20") @Min(1) @Max(100) int size
  ) {
    return catalog.list(false, name(user), false, category, q, delivery, services, featured, sort, page, size);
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
    return catalog.list(false, user.getName(), true, "", "", null, false, false, Sort.latest, page, size);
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

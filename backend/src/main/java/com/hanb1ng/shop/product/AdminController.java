package com.hanb1ng.shop.product;

import static com.hanb1ng.shop.product.Models.*;

import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/v1/admin")
public class AdminController {

  private final CatalogMapper db;
  private final Catalog catalog;

  AdminController(CatalogMapper db, Catalog catalog) {
    this.db = db;
    this.catalog = catalog;
  }

  @PutMapping("/site/config")
  public void saveConfig(@Valid @RequestBody Site input) {
    db.saveSite(input);
  }

  @PostMapping("/categories")
  public void createCategory(@Valid @RequestBody CategoryInput input) {
    db.createCategory(input);
  }

  @PutMapping("/categories/{id}")
  public void updateCategory(@PathVariable long id, @Valid @RequestBody CategoryInput input) {
    if (db.updateCategory(id, input) == 0) throw Catalog.missing();
  }

  @DeleteMapping("/categories/{id}")
  public void deleteCategory(@PathVariable long id) {
    if (db.deleteCategory(id) == 0) throw Catalog.missing();
  }

  @GetMapping("/products")
  public Page adminProducts(
    @RequestParam(defaultValue = "1") @Min(1) @Max(1000000) int page,
    @RequestParam(defaultValue = "20") @Min(1) @Max(100) int size,
    @RequestParam(defaultValue = "") @Size(max = 120) String q
  ) {
    return catalog.list(true, "", false, "", q, null, false, false, Sort.latest, page, size);
  }

  @GetMapping("/products/{slug}")
  public ProductView adminProduct(@PathVariable String slug) {
    return catalog.one(slug, "", true);
  }

  @PostMapping("/products")
  public ProductView createProduct(@Valid @RequestBody ProductInput input) {
    return catalog.save(null, input);
  }

  @PutMapping("/products/{id}")
  public ProductView updateProduct(@PathVariable long id, @Valid @RequestBody ProductInput input) {
    return catalog.save(id, input);
  }

  @DeleteMapping("/products/{id}")
  public void deleteProduct(@PathVariable long id) {
    if (db.delete(id) == 0) throw Catalog.missing();
  }
}

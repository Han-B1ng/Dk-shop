package com.hanb1ng.shop.product;

import static com.hanb1ng.shop.product.Models.*;

import java.util.List;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Controlled read-only facade exposing only published storefront catalog and public site metadata
 * to other modules (such as the M5 support agent). Never exposes drafts, supplier costs, or secrets.
 */
@Service
@Transactional(readOnly = true)
public class PublicCatalogFacade {

  private final Catalog catalog;
  private final CatalogMapper db;
  private final CatalogCache cache;

  PublicCatalogFacade(Catalog catalog, CatalogMapper db, CatalogCache cache) {
    this.catalog = catalog;
    this.db = db;
    this.cache = cache;
  }

  public List<ProductView> searchPublished(String query, int limit) {
    int safeLimit = Math.max(1, Math.min(limit, 10));
    String q = query == null ? "" : query.trim();
    return catalog.list(false, "", false, "", q, null, null, false, false, true, Sort.priority, 1, safeLimit).items();
  }

  public List<ProductView> listPublishedOverview(int limit) {
    int safeLimit = Math.max(1, Math.min(limit, 50));
    return catalog.list(false, "", false, "", "", null, null, false, false, true, Sort.priority, 1, safeLimit).items();
  }

  public ProductView findPublishedBySlug(String slug) {
    if (slug == null || slug.isBlank()) return null;
    try {
      return catalog.one(slug.trim(), "", false);
    } catch (RuntimeException ignored) {
      return null;
    }
  }

  public Site site() {
    return cache.site(db::site);
  }

  public List<Category> categories() {
    return cache.categories(db::categories);
  }
}

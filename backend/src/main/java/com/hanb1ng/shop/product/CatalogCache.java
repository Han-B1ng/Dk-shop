package com.hanb1ng.shop.product;

import static com.hanb1ng.shop.product.Models.*;

import java.time.Duration;
import java.util.List;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Supplier;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

@Component
public class CatalogCache {

  private static final int MAX_ENTRIES = 256;

  private record Entry<T>(T value, long expiresAtNanos) {
    boolean expired(long now) {
      return now >= expiresAtNanos;
    }
  }

  public record ListKey(
    String category,
    String q,
    Delivery delivery,
    FulfillmentTag fulfillment,
    boolean services,
    boolean featured,
    boolean grouped,
    Sort sort,
    int page,
    int size
  ) {}

  public record ShelvesKey(FulfillmentTag fulfillment, boolean grouped) {}

  private final long ttlNanos;
  private volatile Entry<Site> site;
  private volatile Entry<List<Category>> categories;
  private final ConcurrentHashMap<ListKey, Entry<Page>> pages = new ConcurrentHashMap<>();
  private final ConcurrentHashMap<ShelvesKey, Entry<ShelvesResponse>> shelves = new ConcurrentHashMap<>();
  private final ConcurrentHashMap<String, Entry<ProductView>> details = new ConcurrentHashMap<>();

  public CatalogCache(@Value("${shop.cache.public-ttl-seconds:60}") long ttlSeconds) {
    this.ttlNanos = ttlSeconds > 0 ? Duration.ofSeconds(ttlSeconds).toNanos() : 0L;
  }

  public Site site(Supplier<Site> loader) {
    if (ttlNanos <= 0) return loader.get();
    long now = System.nanoTime();
    Entry<Site> cached = this.site;
    if (cached != null && !cached.expired(now)) return cached.value();
    Site loaded = loader.get();
    this.site = new Entry<>(loaded, now + ttlNanos);
    return loaded;
  }

  public List<Category> categories(Supplier<List<Category>> loader) {
    if (ttlNanos <= 0) return loader.get();
    long now = System.nanoTime();
    Entry<List<Category>> cached = this.categories;
    if (cached != null && !cached.expired(now)) return cached.value();
    List<Category> loaded = List.copyOf(loader.get());
    this.categories = new Entry<>(loaded, now + ttlNanos);
    return loaded;
  }

  public Page page(ListKey key, Supplier<Page> loader) {
    if (ttlNanos <= 0) return loader.get();
    long now = System.nanoTime();
    Entry<Page> cached = pages.get(key);
    if (cached != null && !cached.expired(now)) return cached.value();
    Page loaded = loader.get();
    if (pages.size() >= MAX_ENTRIES) pages.clear();
    pages.put(key, new Entry<>(loaded, now + ttlNanos));
    return loaded;
  }

  public ShelvesResponse shelves(ShelvesKey key, Supplier<ShelvesResponse> loader) {
    if (ttlNanos <= 0) return loader.get();
    long now = System.nanoTime();
    Entry<ShelvesResponse> cached = shelves.get(key);
    if (cached != null && !cached.expired(now)) return cached.value();
    ShelvesResponse loaded = loader.get();
    if (shelves.size() >= MAX_ENTRIES) shelves.clear();
    shelves.put(key, new Entry<>(loaded, now + ttlNanos));
    return loaded;
  }

  public ProductView detail(String slug, Supplier<ProductView> loader) {
    if (ttlNanos <= 0) return loader.get();
    long now = System.nanoTime();
    Entry<ProductView> cached = details.get(slug);
    if (cached != null && !cached.expired(now)) return cached.value();
    ProductView loaded = loader.get();
    if (details.size() >= MAX_ENTRIES) details.clear();
    details.put(slug, new Entry<>(loaded, now + ttlNanos));
    return loaded;
  }

  public void evictAll() {
    site = null;
    categories = null;
    pages.clear();
    shelves.clear();
    details.clear();
  }
}

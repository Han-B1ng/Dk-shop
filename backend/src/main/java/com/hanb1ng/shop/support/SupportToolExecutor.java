package com.hanb1ng.shop.support;

import static com.hanb1ng.shop.support.SupportMapper.*;
import static com.hanb1ng.shop.support.SupportModels.*;

import com.hanb1ng.shop.product.Models.ProductView;
import com.hanb1ng.shop.product.Models.Site;
import com.hanb1ng.shop.product.ProductTaxonomyClassifier;
import com.hanb1ng.shop.product.PublicCatalogFacade;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import org.springframework.stereotype.Component;

/**
 * Controlled tool layer for the Support Agent.
 * Strictly delegates to application-layer read-only facades and user-scoped queries;
 * never exposes drafts, supplier costs, secrets, or cross-user records.
 */
@Component
class SupportToolExecutor {

  record ProductSearchResult(
    boolean matched,
    String query,
    List<ProductCard> products,
    List<String> availableCategories
  ) {}

  record CatalogOverviewItem(
    String slug,
    String title,
    String pricingType,
    BigDecimal minPrice,
    String deliveryType
  ) {}

  record SkuCompareResult(boolean matched, List<SkuCompareRow> rows) {}

  record KbSearchResult(boolean matched, List<KbArticle> articles, List<String> availableTitles) {}

  private final PublicCatalogFacade catalog;
  private final SupportMapper db;

  SupportToolExecutor(PublicCatalogFacade catalog, SupportMapper db) {
    this.catalog = catalog;
    this.db = db;
  }

  ProductSearchResult searchProducts(String query, int limit) {
    int safeLimit = Math.max(1, Math.min(limit <= 0 ? 5 : limit, 6));
    String trimmed = query == null ? "" : query.trim();

    if (trimmed.isEmpty()) {
      List<ProductCard> items = catalog.searchPublished("", safeLimit).stream().map(this::toProductCard).toList();
      return new ProductSearchResult(!items.isEmpty(), "", items, availableCategoryNames());
    }

    List<ProductView> items = new ArrayList<>(catalog.searchPublished(trimmed, safeLimit));
    if (items.isEmpty()) {
      List<String> tokens = tokenize(trimmed);
      if (tokens.size() > 1) {
        Set<String> seen = new LinkedHashSet<>();
        for (String token : tokens) {
          if (items.size() >= safeLimit) break;
          for (ProductView candidate : catalog.searchPublished(token, safeLimit)) {
            if (seen.add(candidate.slug())) {
              items.add(candidate);
              if (items.size() >= safeLimit) break;
            }
          }
        }
      }
    }

    List<ProductCard> cards = items.stream().map(this::toProductCard).toList();
    return new ProductSearchResult(!cards.isEmpty(), trimmed, cards, availableCategoryNames());
  }

  List<CatalogOverviewItem> listCatalogOverview() {
    List<ProductView> all = catalog.listPublishedOverview(40);
    if (all == null) return List.of();
    return all
      .stream()
      .map(p -> {
        ProductCard card = toProductCard(p);
        return new CatalogOverviewItem(
          card.slug(),
          card.title(),
          card.pricingType(),
          card.minPrice(),
          card.deliveryType()
        );
      })
      .toList();
  }

  SkuCompareResult compareSkus(List<String> slugs, String query) {
    List<ProductView> targets = new ArrayList<>();
    if (slugs != null) {
      for (String slug : slugs) {
        if (targets.size() >= 3) break;
        ProductView found = catalog.findPublishedBySlug(slug);
        if (found != null && targets.stream().noneMatch(p -> p.slug().equals(found.slug()))) {
          targets.add(found);
        }
      }
    }
    String trimmed = query == null ? "" : query.trim();
    if (targets.isEmpty()) {
      targets.addAll(catalog.searchPublished(trimmed, 3));
    }
    if (targets.isEmpty() && !trimmed.isEmpty()) {
      for (String token : tokenize(trimmed)) {
        if (targets.size() >= 3) break;
        for (ProductView found : catalog.searchPublished(token, 3)) {
          if (targets.stream().noneMatch(p -> p.slug().equals(found.slug()))) {
            targets.add(found);
            if (targets.size() >= 3) break;
          }
        }
      }
    }
    if (targets.isEmpty()) {
      return new SkuCompareResult(false, List.of());
    }

    List<SkuCompareRow> rows = new ArrayList<>();
    for (ProductView p : targets) {
      String cleanTitle = ProductTaxonomyClassifier.cleanDisplayTitle(p.title());
      if (p.skus() == null || p.skus().isEmpty()) {
        rows.add(new SkuCompareRow(
          p.slug(),
          cleanTitle,
          p.pricingType().name().equals("CUSTOM") ? "按需求报价" : "标准咨询",
          null,
          0,
          p.deliveryType().name(),
          p.deliveryNote()
        ));
      } else {
        for (var sku : p.skus()) {
          rows.add(new SkuCompareRow(
            p.slug(),
            cleanTitle,
            sku.name(),
            sku.price(),
            sku.stock(),
            p.deliveryType().name(),
            p.deliveryNote()
          ));
        }
      }
    }
    return new SkuCompareResult(!rows.isEmpty(), rows);
  }

  KbSearchResult searchKb(String query) {
    List<KbArticle> allPublished = db.listKb(true, "");
    if (allPublished == null) allPublished = List.of();
    List<String> availableTitles = allPublished.stream().map(KbArticle::title).limit(12).toList();

    String trimmed = query == null ? "" : query.trim();
    if (trimmed.isEmpty()) {
      return new KbSearchResult(!allPublished.isEmpty(), allPublished.stream().limit(4).toList(), availableTitles);
    }

    List<String> tokens = tokenize(trimmed);
    record ScoredArticle(KbArticle article, int score) {}
    List<ScoredArticle> scored = new ArrayList<>();

    for (KbArticle a : allPublished) {
      String title = safeLower(a.title());
      String keywords = safeLower(a.keywords());
      String content = safeLower(a.content());
      String fullLower = trimmed.toLowerCase(Locale.ROOT);
      int score = 0;
      if (title.contains(fullLower)) score += 6;
      if (keywords.contains(fullLower)) score += 5;
      if (content.contains(fullLower)) score += 2;
      for (String token : tokens) {
        String t = token.toLowerCase(Locale.ROOT);
        if (title.contains(t)) score += 3;
        if (keywords.contains(t)) score += 3;
        if (content.contains(t)) score += 1;
      }
      if (score > 0) {
        scored.add(new ScoredArticle(a, score));
      }
    }

    List<KbArticle> matches = scored
      .stream()
      .sorted(Comparator.comparingInt(ScoredArticle::score).reversed())
      .limit(4)
      .map(ScoredArticle::article)
      .toList();

    return new KbSearchResult(!matches.isEmpty(), matches, availableTitles);
  }

  Map<String, Object> lookupUserTickets(Long userId, String ticketNo) {
    Map<String, Object> out = new LinkedHashMap<>();
    if (userId == null) {
      out.put("loggedIn", false);
      out.put("message", "游客未登录，无法查询个人工单进度，请提示用户先登录账号。");
      return out;
    }
    out.put("loggedIn", true);

    if (ticketNo != null && !ticketNo.isBlank()) {
      TicketRow row = db.findTicket(ticketNo.trim());
      if (row == null || row.userId() != userId.longValue()) {
        out.put("found", false);
        out.put("message", "未找到属于当前账号的工单 " + ticketNo.trim());
        return out;
      }
      List<TicketReply> replies = db.listReplies(row.id());
      List<Map<String, Object>> recentReplies = replies
        .stream()
        .skip(Math.max(0, replies.size() - 3))
        .map(r -> {
          Map<String, Object> rm = new LinkedHashMap<>();
          rm.put("authorRole", r.authorRole().name());
          rm.put("content", trimMax(r.content(), 300));
          rm.put("createdAt", r.createdAt().toString());
          return rm;
        })
        .toList();
      out.put("found", true);
      out.put("ticket", Map.of(
        "ticketNo", row.ticketNo(),
        "ticketType", row.ticketType().name(),
        "status", row.status().name(),
        "subject", row.subject(),
        "updatedAt", row.updatedAt().toString(),
        "recentReplies", recentReplies
      ));
      return out;
    }

    List<TicketSummaryRow> list = db.listTickets(userId, null, null, "");
    List<Map<String, Object>> items = list
      .stream()
      .limit(5)
      .map(t -> {
        Map<String, Object> tm = new LinkedHashMap<>();
        tm.put("ticketNo", t.ticketNo());
        tm.put("ticketType", t.ticketType().name());
        tm.put("status", t.status().name());
        tm.put("subject", t.subject());
        tm.put("replyCount", t.replyCount());
        tm.put("updatedAt", t.updatedAt().toString());
        return tm;
      })
      .toList();
    out.put("count", items.size());
    out.put("tickets", items);
    return out;
  }

  TicketDraftCard prepareTicketDraft(
    TicketType type,
    String subject,
    String productSlug,
    String skuName,
    String details,
    boolean loggedIn
  ) {
    TicketType safeType = type == null ? TicketType.CONSULTATION : type;
    String resolvedSlug = null;
    String resolvedTitle = null;
    if (productSlug != null && !productSlug.isBlank()) {
      ProductView p = catalog.findPublishedBySlug(productSlug);
      if (p != null) {
        resolvedSlug = p.slug();
        resolvedTitle = ProductTaxonomyClassifier.cleanDisplayTitle(p.title());
      }
    }
    String safeSubject = (subject == null || subject.isBlank())
      ? defaultSubject(safeType, resolvedTitle)
      : trimMax(subject.trim(), 160);
    String safeDetails = (details == null || details.isBlank())
      ? "请在提交前补充具体需求、账号/规格或问题描述。"
      : trimMax(details.trim(), 3000);
    return new TicketDraftCard(
      safeType,
      safeSubject,
      resolvedSlug,
      resolvedTitle,
      skuName == null || skuName.isBlank() ? null : trimMax(skuName.trim(), 100),
      safeDetails,
      !loggedIn,
      null
    );
  }

  HandoffCard handoffHuman(String reason, String referenceNo) {
    Site site = catalog.site();
    String telegram = site != null && site.telegram() != null ? site.telegram() : "https://t.me/HAN_B1NG";
    String wechat = site != null && site.wechat() != null ? site.wechat() : "";
    String email = site != null && site.email() != null ? site.email() : "";
    String homepage = site != null && site.homepage() != null ? site.homepage() : "https://hanb1ng.com";
    StringBuilder text = new StringBuilder("你好，我从商城智能客服转接人工");
    if (referenceNo != null && !referenceNo.isBlank()) {
      text.append("，单号：").append(referenceNo.trim());
    }
    if (reason != null && !reason.isBlank()) {
      text.append("，咨询内容：").append(trimMax(reason.trim(), 160));
    }
    text.append("。");
    return new HandoffCard(telegram, wechat, email, homepage, referenceNo, text.toString());
  }

  ProductView findProductBySourcePath(String sourcePath) {
    if (sourcePath == null || !sourcePath.startsWith("/products/")) return null;
    String slug = sourcePath.substring("/products/".length()).split("[/?#]")[0].trim();
    if (slug.isEmpty()) return null;
    return catalog.findPublishedBySlug(slug);
  }

  Map<String, Object> summarizeProductsForLlm(ProductSearchResult result) {
    Map<String, Object> map = new LinkedHashMap<>();
    map.put("matched", result.matched());
    map.put("query", result.query());
    map.put("count", result.products().size());
    map.put("products", result.products());
    if (!result.matched()) {
      map.put("availableCategories", result.availableCategories());
      map.put("hint", "未找到直接匹配该关键词的上架商品。你可以调用 list_catalog_overview 查看全部上架商品目录，或诚实告知用户暂无对应商品并询问需求。");
    }
    return map;
  }

  private List<String> availableCategoryNames() {
    var categories = catalog.categories();
    if (categories == null) return List.of();
    return categories.stream().map(c -> c.name()).limit(10).toList();
  }

  static List<String> tokenize(String raw) {
    if (raw == null || raw.isBlank()) return List.of();
    String[] parts = raw.split("[\\s,，、。？！?!;/|·\\-+]+");
    List<String> tokens = new ArrayList<>();
    for (String p : parts) {
      String t = p.trim();
      if (t.length() >= 2) {
        tokens.add(t);
      }
    }
    return tokens.isEmpty() ? List.of(raw.trim()) : tokens;
  }

  private String safeLower(String s) {
    return s == null ? "" : s.toLowerCase(Locale.ROOT);
  }

  private ProductCard toProductCard(ProductView p) {
    List<SkuCard> skus = p.skus() == null
      ? List.of()
      : p.skus().stream().map(s -> new SkuCard(s.name(), s.price(), s.stock())).toList();
    BigDecimal skuMinPrice = skus.stream().map(SkuCard::price).min(BigDecimal::compareTo).orElse(null);
    boolean isSeries = p.seriesCount() > 1;
    BigDecimal minPrice = (isSeries && p.seriesMinPrice() != null) ? p.seriesMinPrice() : skuMinPrice;
    String displayTitle = (isSeries && p.groupTitle() != null && !p.groupTitle().isBlank())
      ? p.groupTitle()
      : ProductTaxonomyClassifier.cleanDisplayTitle(p.title());
    String summary = p.summary() == null ? "" : p.summary();
    if (isSeries) {
      String range;
      if (p.seriesMinPrice() != null && p.seriesMaxPrice() != null && p.seriesMaxPrice().compareTo(p.seriesMinPrice()) > 0) {
        range = String.format("共 %d 款规格可选，¥%s ~ ¥%s", p.seriesCount(), p.seriesMinPrice().toPlainString(), p.seriesMaxPrice().toPlainString());
      } else if (minPrice != null) {
        range = String.format("共 %d 款规格可选，¥%s 起", p.seriesCount(), minPrice.toPlainString());
      } else {
        range = String.format("共 %d 款规格可选", p.seriesCount());
      }
      summary = summary.isBlank() ? range : range + " · " + summary;
    }
    return new ProductCard(
      p.slug(),
      displayTitle,
      summary,
      p.pricingType().name(),
      p.deliveryType().name(),
      p.deliveryNote(),
      minPrice,
      skus
    );
  }

  private String defaultSubject(TicketType type, String productTitle) {
    String prefix = switch (type) {
      case TOPUP_REQUEST -> "代充需求";
      case CUSTOM_REQUEST -> "定制服务需求";
      case AFTER_SALES -> "售后问题处理";
      case CONSULTATION -> "商品与购买咨询";
    };
    return productTitle == null ? prefix : prefix + " · " + productTitle;
  }

  private String trimMax(String s, int max) {
    return s.length() <= max ? s : s.substring(0, max);
  }

  static String generateTicketNo(TicketType type) {
    String prefix = (type == TicketType.TOPUP_REQUEST || type == TicketType.CUSTOM_REQUEST) ? "RQ" : "TK";
    var now = java.time.LocalDate.now(java.time.ZoneId.of("Asia/Shanghai"));
    String date = String.format("%04d%02d%02d", now.getYear(), now.getMonthValue(), now.getDayOfMonth());
    String rand = UUID.randomUUID().toString().replace("-", "").substring(0, 6).toUpperCase();
    return prefix + "-" + date + "-" + rand;
  }
}

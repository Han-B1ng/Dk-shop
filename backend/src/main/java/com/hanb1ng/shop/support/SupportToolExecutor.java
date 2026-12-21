package com.hanb1ng.shop.support;

import static com.hanb1ng.shop.support.SupportModels.*;

import com.hanb1ng.shop.product.Models.ProductView;
import com.hanb1ng.shop.product.Models.Site;
import com.hanb1ng.shop.product.ProductTaxonomyClassifier;
import com.hanb1ng.shop.product.PublicCatalogFacade;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.stereotype.Component;

/**
 * Controlled tool layer for the M5 Support Agent.
 * Strictly delegates to application-layer read-only facades and never exposes drafts,
 * supplier costs, secrets, or cross-user records.
 */
@Component
class SupportToolExecutor {

  private final PublicCatalogFacade catalog;
  private final SupportMapper db;

  SupportToolExecutor(PublicCatalogFacade catalog, SupportMapper db) {
    this.catalog = catalog;
    this.db = db;
  }

  List<ProductCard> searchProducts(String query, int limit) {
    int safeLimit = Math.max(1, Math.min(limit <= 0 ? 5 : limit, 6));
    List<ProductView> items = catalog.searchPublished(query == null ? "" : query.trim(), safeLimit);
    if (items.isEmpty() && query != null && !query.isBlank()) {
      // Fallback: return top published items so user can see what is available
      items = catalog.searchPublished("", Math.min(4, safeLimit));
    }
    return items.stream().map(this::toProductCard).toList();
  }

  List<SkuCompareRow> compareSkus(List<String> slugs, String query) {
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
    if (targets.isEmpty()) {
      targets.addAll(catalog.searchPublished(query == null ? "" : query.trim(), 3));
    }
    if (targets.isEmpty()) {
      targets.addAll(catalog.searchPublished("", 3));
    }
    List<SkuCompareRow> rows = new ArrayList<>();
    for (ProductView p : targets) {
      String cleanTitle = ProductTaxonomyClassifier.cleanDisplayTitle(p.title());
      if (p.skus() == null || p.skus().isEmpty()) {
        rows.add(new SkuCompareRow(
          p.slug(),
          cleanTitle,
          p.pricingType().name().equals("CUSTOM") ? "按需求报价" : "标准咨询",
          BigDecimal.ZERO,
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
    return rows;
  }

  List<KbArticle> searchKb(String query) {
    List<KbArticle> matches = db.listKb(true, query == null ? "" : query.trim());
    if (matches.isEmpty()) {
      matches = db.listKb(true, "");
    }
    return matches.stream().limit(4).toList();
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

  Map<String, Object> summarizeProductsForLlm(List<ProductCard> cards) {
    Map<String, Object> map = new LinkedHashMap<>();
    map.put("count", cards.size());
    map.put("products", cards);
    return map;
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

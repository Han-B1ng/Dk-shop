package com.hanb1ng.shop.supplier;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.hanb1ng.shop.pricing.PricingModels.PriceRuleMode;
import com.hanb1ng.shop.pricing.PricingService;
import com.hanb1ng.shop.product.CatalogCache;
import com.hanb1ng.shop.product.Models.Attribute;
import com.hanb1ng.shop.product.Models.FormField;
import com.hanb1ng.shop.product.ProductTaxonomyClassifier;
import com.hanb1ng.shop.supplier.HongyuClient.HongyuCommodity;
import com.hanb1ng.shop.supplier.HongyuClient.RawWidget;
import io.swagger.v3.oas.annotations.media.Schema;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.*;
import java.util.regex.Pattern;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.ApplicationRunner;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class SupplierSyncService {

  public static final String SUPPLIER_CODE = "HONGYU";
  private static final String FEATURED_EXTERNAL_ID = "51";
  private static final BigDecimal CHATGPT_PLUS_FIXED_PRICE = new BigDecimal("125.00");
  private static final Logger log = LoggerFactory.getLogger(SupplierSyncService.class);
  private static final Pattern SAFE_KEY = Pattern.compile("[^a-zA-Z0-9_]");
  private static final Pattern LEADING_EMOJI = Pattern.compile("^[\\p{So}\\p{Cs}\\s]+");

  private static final Map<String, String> FIXED_SLUGS = Map.of(
    "51",
    "chatgpt-plus",
    "46",
    "claude-pro",
    "513",
    "gemini-pro",
    "752",
    "kling-ai-standard"
  );

  @Schema(
    requiredProperties = {
      "supplierCode",
      "mode",
      "merchantConfigured",
      "syncedCount",
      "activeCount",
      "lastSyncedAt",
    }
  )
  public record SupplierStatus(
    String supplierCode,
    String mode,
    boolean merchantConfigured,
    long syncedCount,
    long activeCount,
    @Schema(nullable = true) Instant lastSyncedAt
  ) {}

  @Schema(
    requiredProperties = {
      "externalId",
      "rawName",
      "productKind",
      "referencePrice",
      "mapped",
      "remoteActive",
    }
  )
  public record SupplierCatalogItem(
    String externalId,
    String rawName,
    String productKind,
    BigDecimal referencePrice,
    boolean mapped,
    @Schema(nullable = true) Long productId,
    @Schema(nullable = true) String productSlug,
    boolean remoteActive
  ) {}

  @Schema(requiredProperties = { "created", "updated", "deactivated", "totalFetched", "syncedAt" })
  public record SyncResult(
    int created,
    int updated,
    int deactivated,
    int totalFetched,
    Instant syncedAt
  ) {}

  private final HongyuClient client;
  private final SupplierMapper db;
  private final PricingService pricing;
  private final ObjectMapper json;
  private final CatalogCache cache;

  public SupplierSyncService(
    HongyuClient client,
    SupplierMapper db,
    PricingService pricing,
    ObjectMapper json,
    CatalogCache cache
  ) {
    this.client = client;
    this.db = db;
    this.pricing = pricing;
    this.json = json;
    this.cache = cache;
  }

  public SupplierStatus status() {
    return new SupplierStatus(
      SUPPLIER_CODE,
      client.mode(),
      client.isMerchantConfigured(),
      db.countBySupplier(SUPPLIER_CODE),
      db.countActiveBySupplier(SUPPLIER_CODE),
      db.lastSyncedAt(SUPPLIER_CODE)
    );
  }

  public List<SupplierCatalogItem> catalog() {
    var existingByExt = new HashMap<String, SupplierMapper.SupplierProductRow>();
    for (var row : db.findAllBySupplier(SUPPLIER_CODE)) {
      existingByExt.put(row.externalId(), row);
    }
    List<HongyuCommodity> remote;
    try {
      remote = client.fetchPublicCatalog(false);
    } catch (RuntimeException e) {
      log.warn("Failed to fetch remote supplier catalog for admin view: {}", e.getMessage());
      return existingByExt
        .values()
        .stream()
        .map(r ->
          new SupplierCatalogItem(
            r.externalId(),
            r.rawName(),
            r.productKind(),
            r.referencePrice(),
            r.productId() != null,
            r.productId(),
            r.productSlug(),
            r.remoteActive()
          )
        )
        .toList();
    }

    List<SupplierCatalogItem> items = new ArrayList<>(remote.size());
    for (var c : remote) {
      var mapped = existingByExt.get(c.externalId());
      items.add(
        new SupplierCatalogItem(
          c.externalId(),
          c.name(),
          classifyKind(c),
          c.price(),
          mapped != null && mapped.productId() != null,
          mapped == null ? null : mapped.productId(),
          mapped == null ? null : mapped.productSlug(),
          c.inStock()
        )
      );
    }
    return items;
  }

  @Transactional
  public SyncResult sync(boolean forceRefresh) {
    List<HongyuCommodity> commodities = client.fetchPublicCatalog(forceRefresh);
    return syncItems(commodities);
  }

  @Transactional
  public SyncResult syncItems(List<HongyuCommodity> commodities) {
    Instant now = Instant.now();
    Map<String, Long> categoryIds = new HashMap<>();
    for (String slug : List.of("openai", "coding-ai", "gemini", "creative-office", "accounts", "services")) {
      Long id = db.findCategoryIdBySlug(slug);
      if (id != null) categoryIds.put(slug, id);
    }
    Long fallbackCategoryId = categoryIds.get("creative-office");
    if (fallbackCategoryId == null) {
      throw new IllegalStateException("缺少基础分类 creative-office，请检查数据库迁移 V11");
    }

    var existingByExt = new HashMap<String, SupplierMapper.SupplierProductRow>();
    for (var row : db.findAllBySupplier(SUPPLIER_CODE)) {
      existingByExt.put(row.externalId(), row);
    }

    Set<String> seenExternalIds = new HashSet<>();
    int created = 0;
    int updated = 0;

    for (var c : commodities) {
      seenExternalIds.add(c.externalId());
      String kind = classifyKind(c);
      String tagsText = c.tags() == null ? "" : String.join(" ", c.tags());
      var cleaned = cleanTitle(c);
      String title = cleaned.title();
      String summary = buildSummary(kind, cleaned.note());
      String deliveryNote = buildDeliveryNote(cleaned.note());
      var taxonomy = ProductTaxonomyClassifier.classify(
        c.externalId(),
        "SUPPLIER",
        "COST_PLUS",
        c.name(),
        summary,
        tagsText
      );
      long categoryId = categoryIds.getOrDefault(taxonomy.categorySlug(), fallbackCategoryId);
      var existing = existingByExt.get(c.externalId());

      if (existing != null && existing.productId() != null && db.lockProduct(existing.productId()) != null) {
        db.upsertSupplierProduct(
          SUPPLIER_CODE,
          c.externalId(),
          existing.productId(),
          truncate(c.name(), 255),
          kind,
          c.price(),
          c.inStock(),
          now
        );
        if (!Boolean.TRUE.equals(db.isTaxonomyLocked(existing.productId()))) {
          db.updateUnlockedTaxonomy(
            existing.productId(),
            title,
            summary,
            deliveryNote,
            categoryId,
            taxonomy.sortOrder(),
            taxonomy.fulfillmentTag(),
            taxonomy.groupKey(),
            taxonomy.groupTitle(),
            taxonomy.variantLabel()
          );
        }
        if (db.countSkus(existing.productId()) == 0) {
          BigDecimal initialDisplay = pricing.calculateInitialDisplayPrice(
            c.price(),
            PriceRuleMode.INHERIT,
            null
          );
          db.insertSku(existing.productId(), extractSkuName(c.name()), c.price(), initialDisplay, 1);
        }
        pricing.syncSupplierReferencePrice(existing.productId(), c.price());
        updated++;
      } else {
        String slug = resolveUniqueSlug(c);
        String iconText = detectIcon(c);
        String description = buildDescription(c, kind);
        String extraConfig = serializeExtraConfig(buildAttributes(c, kind), buildFormFields(c, kind));
        boolean featured = FEATURED_EXTERNAL_ID.equals(c.externalId());
        boolean pinChatGptPrice =
          featured && c.price() != null && c.price().compareTo(CHATGPT_PLUS_FIXED_PRICE) <= 0;
        PriceRuleMode ruleMode = pinChatGptPrice ? PriceRuleMode.FIXED_PRICE : PriceRuleMode.INHERIT;
        BigDecimal ruleValue = pinChatGptPrice ? CHATGPT_PLUS_FIXED_PRICE : null;
        BigDecimal displayPrice = pricing.calculateInitialDisplayPrice(c.price(), ruleMode, ruleValue);

        long productId = db.insertSupplierProduct(
          categoryId,
          slug,
          title,
          summary,
          iconText,
          c.cover(),
          deliveryNote,
          description,
          extraConfig,
          featured,
          ruleMode.name(),
          ruleValue,
          taxonomy.sortOrder(),
          taxonomy.fulfillmentTag(),
          taxonomy.groupKey(),
          taxonomy.groupTitle(),
          taxonomy.variantLabel()
        );
        db.insertSku(productId, extractSkuName(c.name()), c.price(), displayPrice, 1);
        db.upsertSupplierProduct(
          SUPPLIER_CODE,
          c.externalId(),
          productId,
          truncate(c.name(), 255),
          kind,
          c.price(),
          c.inStock(),
          now
        );
        created++;
      }
    }

    int deactivated = 0;
    for (var existing : existingByExt.values()) {
      if (!seenExternalIds.contains(existing.externalId()) && existing.remoteActive()) {
        if (existing.productId() != null) db.lockProduct(existing.productId());
        db.markInactive(SUPPLIER_CODE, existing.externalId(), now);
        deactivated++;
      }
    }

    cache.evictAll();
    log.info(
      "Supplier sync finished: fetched={}, created={}, updated={}, deactivated={}",
      commodities.size(),
      created,
      updated,
      deactivated
    );
    return new SyncResult(created, updated, deactivated, commodities.size(), now);
  }

  @Configuration(proxyBeanMethods = false)
  static class Startup {
    @Bean
    @ConditionalOnProperty(name = "shop.supplier.sync-on-startup", havingValue = "true", matchIfMissing = true)
    ApplicationRunner supplierStartupSync(
      SupplierSyncService service, @Value("${shop.orders.enabled:false}") boolean simulatedOrders
    ) {
      return args -> {
        if (simulatedOrders) return;
        try {
          service.sync(false);
        } catch (Exception e) {
          log.warn("Startup supplier sync degraded gracefully: {}", e.getMessage());
        }
      };
    }
  }

  static String classifyKind(HongyuCommodity c) {
    String name = c.name() == null ? "" : c.name();
    if (name.contains("成品账号") || name.contains("成品号")) {
      return "GOODS";
    }
    String combined = name + " " + String.join(" ", c.tags() == null ? List.of() : c.tags());
    for (String kw : List.of(
      "直充",
      "代充",
      "官方充值",
      "代开通",
      "代扫码",
      "点数充值",
      "自助充值",
      "续费",
      "充值",
      "订阅到你账号"
    )) {
      if (combined.contains(kw)) {
        return "RECHARGE";
      }
    }
    return "GOODS";
  }

  private String resolveUniqueSlug(HongyuCommodity c) {
    String base = baseSlug(c);
    if (db.findProductIdBySlug(base) == null) return base;
    String fallback = "hy-" + sanitizeSlugPart(c.externalId());
    if (db.findProductIdBySlug(fallback) == null) return fallback;
    return fallback + "-" + Math.abs(c.name().hashCode() % 1000);
  }

  static String baseSlug(HongyuCommodity c) {
    String fixed = FIXED_SLUGS.get(c.externalId());
    if (fixed != null) return fixed;
    String idPart = sanitizeSlugPart(c.externalId());
    String brandPrefix = detectBrandSlug(c);
    if (brandPrefix != null) {
      return brandPrefix + "-" + idPart;
    }
    return "hy-" + idPart;
  }

  private static String sanitizeSlugPart(String raw) {
    String s = raw == null ? "" : raw.toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9]+", "-");
    s = s.replaceAll("^-+|-+$", "");
    return s.isEmpty() ? "item" : s;
  }

  private static String detectBrandSlug(HongyuCommodity c) {
    String text = ((c.name() == null ? "" : c.name()) + " " + (c.categoryName() == null ? "" : c.categoryName()))
      .toLowerCase(Locale.ROOT);
    if (text.contains("chatgpt") || text.contains("gpt") || text.contains("codex")) return "chatgpt";
    if (text.contains("claude")) return "claude";
    if (text.contains("gemini")) return "gemini";
    if (text.contains("grok")) return "grok";
    if (text.contains("cursor")) return "cursor";
    if (text.contains("midjourney")) return "midjourney";
    if (text.contains("perplexity")) return "perplexity";
    if (text.contains("kling") || text.contains("可灵")) return "kling";
    if (text.contains("canva")) return "canva";
    if (text.contains("capcut") || text.contains("剪映")) return "capcut";
    if (text.contains("youtube") || text.contains("油管")) return "youtube";
    if (text.contains("heygen")) return "heygen";
    if (text.contains("muse")) return "muse";
    if (text.contains("microsoft") || text.contains("office")) return "microsoft";
    if (text.contains("google") || text.contains("谷歌")) return "google";
    return null;
  }

  static String detectBrandLabel(HongyuCommodity c) {
    String text = ((c.name() == null ? "" : c.name()) + " " + (c.categoryName() == null ? "" : c.categoryName()))
      .toLowerCase(Locale.ROOT);
    if (text.contains("chatgpt") || text.contains("gpt") || text.contains("codex")) return "ChatGPT / OpenAI";
    if (text.contains("claude")) return "Claude";
    if (text.contains("gemini")) return "Gemini";
    if (text.contains("grok") && text.contains("cursor")) return "Grok / X / Cursor";
    if (text.contains("grok")) return "Grok";
    if (text.contains("cursor")) return "Cursor";
    if (text.contains("midjourney")) return "Midjourney";
    if (text.contains("perplexity")) return "Perplexity";
    if (text.contains("kling") || text.contains("可灵")) return "可灵 AI";
    if (text.contains("canva")) return "Canva";
    if (text.contains("capcut") || text.contains("剪映")) return "CapCut";
    if (text.contains("youtube") || text.contains("油管")) return "YouTube";
    if (text.contains("heygen")) return "HeyGen";
    if (text.contains("muse")) return "Muse AI";
    if (text.contains("microsoft") || text.contains("office")) return "Microsoft 365";
    if (text.contains("google") || text.contains("谷歌")) return "Google";
    return c.categoryName() != null && !c.categoryName().isBlank() ? truncate(c.categoryName(), 40) : "数字服务";
  }

  static String detectIcon(HongyuCommodity c) {
    String text = ((c.name() == null ? "" : c.name()) + " " + (c.categoryName() == null ? "" : c.categoryName()))
      .toLowerCase(Locale.ROOT);
    if (text.contains("chatgpt") || text.contains("gpt") || text.contains("codex")) return "G";
    if (text.contains("claude")) return "✳";
    if (text.contains("gemini")) return "✦";
    if (text.contains("kling") || text.contains("可灵")) return "K";
    if (text.contains("cursor") && !text.contains("grok")) return "C";
    if (text.contains("midjourney")) return "M";
    if (text.contains("grok")) return "X";
    if (text.contains("perplexity")) return "P";
    if (text.contains("canva")) return "Cv";
    if (text.contains("capcut") || text.contains("剪映")) return "Cc";
    if (text.contains("youtube") || text.contains("油管")) return "▶";
    if (text.contains("heygen")) return "H";
    if (text.contains("muse")) return "Mu";
    if (text.contains("microsoft") || text.contains("office")) return "⊞";
    if (text.contains("google") || text.contains("谷歌")) return "Go";
    return "◈";
  }

  static SupplierTitleCleaner.CleanedTitle cleanTitle(HongyuCommodity c) {
    if (FEATURED_EXTERNAL_ID.equals(c.externalId())) {
      return new SupplierTitleCleaner.CleanedTitle("ChatGPT Plus 官方直充月卡", "");
    }
    var cleaned = SupplierTitleCleaner.clean(c.name());
    if (cleaned.title().isEmpty()) {
      String fallback = LEADING_EMOJI.matcher(c.name()).replaceFirst("").trim();
      return new SupplierTitleCleaner.CleanedTitle(truncate(fallback.isEmpty() ? c.name().trim() : fallback, 120), cleaned.note());
    }
    return cleaned;
  }

  static String buildTitle(HongyuCommodity c) {
    return cleanTitle(c).title();
  }

  static String buildSummary(String kind) {
    return buildSummary(kind, "");
  }

  static String buildSummary(String kind, String note) {
    String base = "RECHARGE".equals(kind) ? "官方账号代充 · 实时参考价" : "数字订阅商品 · 实时参考价";
    if (note == null || note.isBlank()) return base;
    return truncate(base + "｜" + note.trim(), 255);
  }

  static String buildDeliveryNote(String note) {
    if (note == null || note.isBlank()) {
      return SupplierAdapter.DEFAULT_UNAVAILABLE_REASON;
    }
    return truncate(note.trim() + "｜" + SupplierAdapter.DEFAULT_UNAVAILABLE_REASON, 255);
  }

  static String buildDescription(HongyuCommodity c, String kind) {
    String modeDesc = "RECHARGE".equals(kind)
      ? "本商品为官方账号代充 / 直充服务，价格同步实时公开参考价。请先私信确认当前可充状态与所需信息，切勿在公开备注中发送主密码。"
      : "本商品为数字订阅 / 成品账号类商品，价格同步实时公开参考价。请先私信确认最新库存、质保说明及交付方式。";
    return buildTitle(c) + "\n\n" + modeDesc;
  }

  static String extractPeriod(String name) {
    String lower = name == null ? "" : name.toLowerCase(Locale.ROOT);
    if (lower.contains("年费") || lower.contains("年卡") || lower.contains("12 个月") || lower.contains("12个月") || lower.contains("1年") || lower.contains("年plus")) {
      return "年卡 / 12 个月";
    }
    if (lower.contains("季卡") || lower.contains("3个月") || lower.contains("3 个月")) {
      return "季卡 / 3 个月";
    }
    if (lower.contains("月卡") || lower.contains("月费") || lower.contains("一个月") || lower.contains("1个月") || lower.contains("1 个月") || lower.contains("30天") || lower.contains("30 天")) {
      return "月卡 / 30 天";
    }
    if (lower.contains("接码") || lower.contains("扫码") || lower.contains("点数") || lower.contains("美刀") || lower.contains("额度")) {
      return "按次 / 额度";
    }
    return "标准规格";
  }

  static String extractSkuName(String name) {
    String period = extractPeriod(name);
    if ("年卡 / 12 个月".equals(period)) return "年卡";
    if ("季卡 / 3 个月".equals(period)) return "季卡";
    if ("月卡 / 30 天".equals(period)) return "月卡";
    return "标准版";
  }

  static List<Attribute> buildAttributes(HongyuCommodity c, String kind) {
    String deliveryMode;
    String lower = c.name().toLowerCase(Locale.ROOT);
    if ("RECHARGE".equals(kind)) {
      deliveryMode = "官方代充 / 直充";
    } else if (lower.contains("cdk") || lower.contains("卡密")) {
      deliveryMode = "兑换码 / 卡密";
    } else if (lower.contains("接码")) {
      deliveryMode = "接码服务";
    } else {
      deliveryMode = "成品账号 / 自动发卡";
    }
    return List.of(
      new Attribute("交付形态", deliveryMode),
      new Attribute("适用品牌", detectBrandLabel(c)),
      new Attribute("规格周期", extractPeriod(c.name())),
      new Attribute("报价说明", "实时公开参考价")
    );
  }

  static List<FormField> buildFormFields(HongyuCommodity c, String kind) {
    if (c.widgets() != null && !c.widgets().isEmpty()) {
      List<FormField> fields = new ArrayList<>();
      Set<String> usedKeys = new HashSet<>();
      int idx = 1;
      for (RawWidget w : c.widgets()) {
        String key = SAFE_KEY.matcher(w.name() == null ? "" : w.name()).replaceAll("");
        if (key.isEmpty()) key = "field_" + idx;
        if (key.length() > 40) key = key.substring(0, 40);
        while (!usedKeys.add(key)) {
          key = "field_" + (++idx);
        }
        String label = (w.title() == null || w.title().isBlank()) ? key : truncate(w.title(), 60);
        String lower = (label + " " + key + " " + (w.placeholder() == null ? "" : w.placeholder())).toLowerCase(
          Locale.ROOT
        );
        boolean sensitive = lower.contains("密码") || lower.contains("password") || lower.contains("secret") || lower.contains("token");
        String type = mapWidgetType(w.type(), w.options());
        String placeholder = sensitive
          ? "沟通确认后再提供，请勿在此直接发送主密码"
          : (w.placeholder() == null || w.placeholder().isBlank() ? "请输入" + label : truncate(w.placeholder(), 120));
        boolean required = !sensitive && w.required();
        List<String> options = "select".equals(type) ? w.options() : List.of();
        fields.add(new FormField(key, label, type, placeholder, required, options));
        idx++;
      }
      if (!fields.isEmpty()) return List.copyOf(fields);
    }

    if ("RECHARGE".equals(kind)) {
      return List.of(
        new FormField(
          "account",
          "充值账号 / 邮箱",
          "text",
          "输入需充值的账号或邮箱（请勿在此填密码）",
          true,
          List.of()
        ),
        new FormField(
          "note",
          "备注说明",
          "text",
          "可选：当前订阅状态或充值时间要求",
          false,
          List.of()
        )
      );
    }
    return List.of();
  }

  private static String mapWidgetType(String rawType, List<String> options) {
    String t = rawType == null ? "" : rawType.toLowerCase(Locale.ROOT);
    if ("select".equals(t) || "radio".equals(t) || (options != null && !options.isEmpty())) {
      return "select";
    }
    if ("textarea".equals(t)) return "textarea";
    if ("email".equals(t)) return "email";
    return "text";
  }

  private String serializeExtraConfig(List<Attribute> attributes, List<FormField> formFields) {
    Map<String, Object> config = new LinkedHashMap<>();
    config.put("attributes", attributes);
    config.put("formFields", formFields);
    try {
      return json.writeValueAsString(config);
    } catch (JsonProcessingException e) {
      throw new IllegalStateException("Failed to serialize extra_config", e);
    }
  }

  private static String truncate(String s, int max) {
    if (s == null) return "";
    return s.length() <= max ? s : s.substring(0, max);
  }
}

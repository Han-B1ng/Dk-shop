package com.hanb1ng.shop.product;

import static com.hanb1ng.shop.product.CatalogMapper.*;
import static com.hanb1ng.shop.product.Models.*;
import static java.util.stream.Collectors.*;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.hanb1ng.shop.supplier.SupplierAdapter;
import java.math.BigDecimal;
import java.util.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

@Service
@Transactional(readOnly = true)
class Catalog {

  private static final TypeReference<List<Attribute>> ATTRIBUTES_TYPE = new TypeReference<>() {};
  private static final TypeReference<List<FormField>> FORM_FIELDS_TYPE = new TypeReference<>() {};

  private record ExtraUi(List<Attribute> attributes, List<FormField> formFields) {}

  private final CatalogMapper db;
  private final SupplierAdapter supplier;
  private final ObjectMapper json;
  private final CatalogCache cache;

  Catalog(CatalogMapper db, SupplierAdapter supplier, ObjectMapper json) {
    this(db, supplier, json, new CatalogCache(0));
  }

  @Autowired
  Catalog(CatalogMapper db, SupplierAdapter supplier, ObjectMapper json, CatalogCache cache) {
    this.db = db;
    this.supplier = supplier;
    this.json = json;
    this.cache = cache;
  }

  String reason(Row p, List<Sku> skus) {
    if (p.status() != Status.PUBLISHED) return "商品未上架";
    if (
      p.pricingType() == Pricing.CUSTOM || p.deliveryType() == Delivery.CONTACT
    ) return "请私信确认需求与报价";
    if (p.sourceType() == Source.SUPPLIER) {
      try {
        if (!supplier.available(p.id())) {
          String msg = supplier.unavailableReason(p.id());
          return (msg == null || msg.isBlank()) ? SupplierAdapter.DEFAULT_UNAVAILABLE_REASON : msg;
        }
      } catch (RuntimeException e) {
        return SupplierAdapter.DEFAULT_UNAVAILABLE_REASON;
      }
    }
    if (p.pricingType() == Pricing.COST_PLUS && p.sourceType() != Source.SUPPLIER) return "暂未开放购买";
    if (skus.isEmpty()) return "暂无可选规格";
    if (skus.stream().noneMatch(s -> s.stock() > 0)) return "库存不足";
    return null;
  }

  private ExtraUi parseExtraUi(String raw, boolean includeFormFields) {
    if (raw == null || raw.isBlank()) return new ExtraUi(List.of(), List.of());
    try {
      JsonNode root = json.readTree(raw);
      if (root == null || !root.isObject()) return new ExtraUi(List.of(), List.of());
      List<Attribute> attrs = List.of();
      JsonNode attrNode = root.get("attributes");
      if (attrNode != null && attrNode.isArray()) {
        try {
          attrs = json.convertValue(attrNode, ATTRIBUTES_TYPE);
          if (attrs == null) attrs = List.of();
        } catch (IllegalArgumentException ignored) {
          attrs = List.of();
        }
      }
      List<FormField> fields = List.of();
      if (includeFormFields) {
        JsonNode fieldNode = root.get("formFields");
        if (fieldNode != null && fieldNode.isArray()) {
          try {
            fields = json.convertValue(fieldNode, FORM_FIELDS_TYPE);
            if (fields == null) fields = List.of();
          } catch (IllegalArgumentException ignored) {
            fields = List.of();
          }
        }
      }
      return new ExtraUi(attrs, fields);
    } catch (Exception ignored) {
      return new ExtraUi(List.of(), List.of());
    }
  }

  private String mergeExtraConfig(String existingRaw, ProductInput p) {
    ObjectNode root = json.createObjectNode();
    if (existingRaw != null && !existingRaw.isBlank()) {
      try {
        JsonNode parsed = json.readTree(existingRaw);
        if (parsed != null && parsed.isObject()) {
          root = (ObjectNode) parsed;
        }
      } catch (Exception ignored) {
        root = json.createObjectNode();
      }
    }
    if (p.attributes() != null) {
      root.set("attributes", json.valueToTree(p.attributes()));
    }
    if (p.formFields() != null) {
      root.set("formFields", json.valueToTree(p.formFields()));
    }
    try {
      return json.writeValueAsString(root);
    } catch (JsonProcessingException e) {
      throw new IllegalStateException("Failed to serialize extra_config", e);
    }
  }

  private static BigDecimal minPriceOf(List<Sku> skus) {
    return skus
      .stream()
      .map(Sku::price)
      .filter(Objects::nonNull)
      .min(BigDecimal::compareTo)
      .orElse(null);
  }

  private ProductView view(
    Row p,
    List<Sku> skus,
    List<String> images,
    int seriesCount,
    BigDecimal seriesMinPrice,
    BigDecimal seriesMaxPrice,
    List<SeriesVariantPreview> seriesVariants,
    List<SiblingProduct> siblings,
    boolean slim
  ) {
    String reason = reason(p, skus);
    ExtraUi extra = parseExtraUi(p.extraConfig(), !slim);
    return new ProductView(
      p.id(),
      p.categoryId(),
      p.slug(),
      p.title(),
      p.summary(),
      p.iconText(),
      p.coverImage(),
      p.deliveryNote(),
      slim ? "" : p.description(),
      p.sourceType(),
      p.pricingType(),
      p.deliveryType(),
      p.status(),
      skus,
      slim ? List.of() : images,
      p.favorite(),
      p.featured(),
      extra.attributes(),
      slim ? List.of() : extra.formFields(),
      p.priceSyncedAt(),
      reason == null,
      reason,
      p.sortOrder(),
      p.fulfillmentTag(),
      p.groupKey(),
      p.groupTitle(),
      p.variantLabel(),
      p.taxonomyLocked(),
      seriesCount,
      seriesMinPrice,
      seriesMaxPrice,
      seriesVariants,
      siblings
    );
  }

  private ProductView view(Row p, List<Sku> skus, List<String> images, boolean slim) {
    return view(p, skus, images, 1, minPriceOf(skus), minPriceOf(skus), List.of(), List.of(), slim);
  }

  private List<ProductView> views(List<Row> rows, boolean admin, boolean slim) {
    if (rows.isEmpty()) return List.of();
    var ids = rows.stream().map(Row::id).toList();
    var skus = db
      .skus(ids, admin)
      .stream()
      .collect(
        groupingBy(SkuRow::productId, mapping(s -> new Sku(s.name(), s.price(), s.stock()), toList()))
      );
    Map<Long, List<String>> images = slim
      ? Map.of()
      : db
        .images(ids)
        .stream()
        .collect(groupingBy(ImageRow::productId, mapping(ImageRow::url, toList())));
    return rows
      .stream()
      .map(row ->
        view(row, skus.getOrDefault(row.id(), List.of()), images.getOrDefault(row.id(), List.of()), slim)
      )
      .toList();
  }

  private List<ProductView> collapseSeries(List<ProductView> flat) {
    if (flat.isEmpty()) return List.of();
    Map<String, List<ProductView>> buckets = new LinkedHashMap<>();
    List<Object> order = new ArrayList<>();
    for (ProductView item : flat) {
      String gk = item.groupKey();
      if (gk == null || gk.isBlank()) {
        order.add(item);
      } else {
        String key = item.categoryId() + "::" + gk;
        if (!buckets.containsKey(key)) {
          buckets.put(key, new ArrayList<>());
          order.add(key);
        }
        buckets.get(key).add(item);
      }
    }

    List<ProductView> result = new ArrayList<>(order.size());
    for (Object entry : order) {
      if (entry instanceof ProductView single) {
        result.add(single);
      } else {
        List<ProductView> members = buckets.get((String) entry);
        members.sort(
          Comparator.comparingInt(ProductView::sortOrder).thenComparingLong(ProductView::id)
        );
        ProductView rep = members.getFirst();
        if (members.size() == 1) {
          result.add(rep);
        } else {
          List<ProductView> priceSorted = new ArrayList<>(members);
          priceSorted.sort(
            Comparator.comparing((ProductView m) -> minPriceOf(m.skus()), Comparator.nullsLast(BigDecimal::compareTo))
              .thenComparingInt(ProductView::sortOrder)
              .thenComparingLong(ProductView::id)
          );
          BigDecimal min = null;
          BigDecimal max = null;
          List<SeriesVariantPreview> previews = new ArrayList<>(priceSorted.size());
          for (ProductView m : priceSorted) {
            BigDecimal p = minPriceOf(m.skus());
            if (p != null) {
              if (min == null || p.compareTo(min) < 0) min = p;
              if (max == null || p.compareTo(max) > 0) max = p;
            }
            previews.add(
              new SeriesVariantPreview(
                m.slug(),
                m.title(),
                (m.variantLabel() != null && !m.variantLabel().isBlank()) ? m.variantLabel() : m.title(),
                m.fulfillmentTag(),
                p,
                m.purchasable()
              )
            );
          }
          String title = (rep.groupTitle() != null && !rep.groupTitle().isBlank())
            ? rep.groupTitle()
            : rep.title();
          result.add(
            new ProductView(
              rep.id(),
              rep.categoryId(),
              rep.slug(),
              rep.title(),
              rep.summary(),
              rep.iconText(),
              rep.coverImage(),
              rep.deliveryNote(),
              rep.description(),
              rep.sourceType(),
              rep.pricingType(),
              rep.deliveryType(),
              rep.status(),
              rep.skus(),
              rep.images(),
              rep.favorite(),
              rep.featured(),
              rep.attributes(),
              rep.formFields(),
              rep.priceSyncedAt(),
              rep.purchasable(),
              rep.unavailableReason(),
              rep.sortOrder(),
              rep.fulfillmentTag(),
              rep.groupKey(),
              title,
              rep.variantLabel(),
              rep.taxonomyLocked(),
              members.size(),
              min,
              max,
              List.copyOf(previews),
              List.of()
            )
          );
        }
      }
    }
    return result;
  }

  public ProductView one(String slug, String username, boolean admin) {
    if (!admin && (username == null || username.isEmpty())) {
      return cache.detail(slug, () -> loadOne(slug, "", false));
    }
    return loadOne(slug, username, admin);
  }

  private ProductView loadOne(String slug, String username, boolean admin) {
    var row = db.find(slug, username, admin);
    if (row == null) throw missing();
    ProductView base = views(List.of(row), admin, false).getFirst();
    if (row.groupKey() == null || row.groupKey().isBlank()) {
      return base;
    }
    List<Row> siblingRows = db.findSiblings(row.groupKey(), username);
    if (siblingRows.size() <= 1) {
      return base;
    }
    List<ProductView> siblingViews = new ArrayList<>(views(siblingRows, false, true));
    siblingViews.sort(
      Comparator.comparing((ProductView s) -> minPriceOf(s.skus()), Comparator.nullsLast(BigDecimal::compareTo))
        .thenComparingInt(ProductView::sortOrder)
        .thenComparingLong(ProductView::id)
    );
    List<SiblingProduct> siblings = siblingViews
      .stream()
      .map(s ->
        new SiblingProduct(
          s.id(),
          s.slug(),
          s.title(),
          (s.variantLabel() != null && !s.variantLabel().isBlank()) ? s.variantLabel() : s.title(),
          s.fulfillmentTag(),
          minPriceOf(s.skus()),
          s.purchasable()
        )
      )
      .toList();
    return new ProductView(
      base.id(),
      base.categoryId(),
      base.slug(),
      base.title(),
      base.summary(),
      base.iconText(),
      base.coverImage(),
      base.deliveryNote(),
      base.description(),
      base.sourceType(),
      base.pricingType(),
      base.deliveryType(),
      base.status(),
      base.skus(),
      base.images(),
      base.favorite(),
      base.featured(),
      base.attributes(),
      base.formFields(),
      base.priceSyncedAt(),
      base.purchasable(),
      base.unavailableReason(),
      base.sortOrder(),
      base.fulfillmentTag(),
      base.groupKey(),
      base.groupTitle(),
      base.variantLabel(),
      base.taxonomyLocked(),
      siblings.size(),
      siblings.stream().map(SiblingProduct::minPrice).filter(Objects::nonNull).min(BigDecimal::compareTo).orElse(null),
      siblings.stream().map(SiblingProduct::minPrice).filter(Objects::nonNull).max(BigDecimal::compareTo).orElse(null),
      List.of(),
      siblings
    );
  }

  public Page list(
    boolean admin,
    String username,
    boolean favorites,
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
  ) {
    String trimmedQuery = q == null ? "" : q.trim();
    Sort effectiveSort = sort == null ? Sort.priority : sort;
    if (!admin && !favorites && (username == null || username.isEmpty())) {
      var key = new CatalogCache.ListKey(
        category,
        trimmedQuery,
        delivery,
        fulfillment,
        services,
        featured,
        grouped,
        effectiveSort,
        page,
        size
      );
      return cache.page(key, () ->
        loadList(
          false,
          "",
          false,
          category,
          trimmedQuery,
          delivery,
          fulfillment,
          services,
          featured,
          grouped,
          effectiveSort,
          page,
          size
        )
      );
    }
    return loadList(
      admin,
      username,
      favorites,
      category,
      trimmedQuery,
      delivery,
      fulfillment,
      services,
      featured,
      grouped,
      effectiveSort,
      page,
      size
    );
  }

  private Page loadList(
    boolean admin,
    String username,
    boolean favorites,
    String category,
    String trimmedQuery,
    Delivery delivery,
    FulfillmentTag fulfillment,
    boolean services,
    boolean featured,
    boolean grouped,
    Sort sort,
    int page,
    int size
  ) {
    if (grouped && !admin && !favorites) {
      var allFilter = new CatalogMapper.Filter(
        false,
        username,
        false,
        category,
        trimmedQuery,
        delivery,
        fulfillment,
        services,
        featured,
        sort,
        0,
        Integer.MAX_VALUE
      );
      List<ProductView> collapsed = new ArrayList<>(collapseSeries(views(db.listAll(allFilter), false, true)));
      sortProductViews(collapsed, sort);
      long total = collapsed.size();
      int from = Math.min((page - 1) * size, collapsed.size());
      int to = Math.min(from + size, collapsed.size());
      return new Page(collapsed.subList(from, to), total, page, size);
    }
    var filter = new CatalogMapper.Filter(
      admin,
      username,
      favorites,
      category,
      trimmedQuery,
      delivery,
      fulfillment,
      services,
      featured,
      sort,
      (page - 1) * size,
      size
    );
    return new Page(views(db.list(filter), admin, !admin), db.count(filter), page, size);
  }

  private static void sortProductViews(List<ProductView> items, Sort sort) {
    Comparator<ProductView> byPrice = Comparator.comparing(
      p -> {
        BigDecimal v = p.seriesCount() > 1 ? p.seriesMinPrice() : minPriceOf(p.skus());
        return v;
      },
      Comparator.nullsLast(BigDecimal::compareTo)
    );
    switch (sort) {
      case price_asc -> items.sort(byPrice.thenComparingInt(ProductView::sortOrder).thenComparingLong(ProductView::id));
      case price_desc -> items.sort(
        Comparator.comparing(
          (ProductView p) -> p.seriesCount() > 1 ? p.seriesMinPrice() : minPriceOf(p.skus()),
          Comparator.nullsLast(Comparator.reverseOrder())
        ).thenComparingInt(ProductView::sortOrder).thenComparingLong(ProductView::id)
      );
      case latest -> items.sort(Comparator.comparingLong(ProductView::id).reversed());
      case priority -> items.sort(
        Comparator.comparingInt(ProductView::sortOrder).thenComparingLong(ProductView::id)
      );
    }
  }

  public ShelvesResponse shelves(String username, FulfillmentTag fulfillment, boolean grouped) {
    if (username == null || username.isEmpty()) {
      var key = new CatalogCache.ShelvesKey(fulfillment, grouped);
      return cache.shelves(key, () -> loadShelves("", fulfillment, grouped));
    }
    return loadShelves(username, fulfillment, grouped);
  }

  private ShelvesResponse loadShelves(String username, FulfillmentTag fulfillment, boolean grouped) {
    List<Category> cats = db.categories();
    var filter = new CatalogMapper.Filter(
      false,
      username,
      false,
      "",
      "",
      null,
      fulfillment,
      false,
      false,
      Sort.priority,
      0,
      Integer.MAX_VALUE
    );
    List<ProductView> all = views(db.listAll(filter), false, true);
    Map<Long, List<ProductView>> byCat = all
      .stream()
      .collect(groupingBy(ProductView::categoryId, LinkedHashMap::new, toList()));

    List<Shelf> shelves = new ArrayList<>();
    long totalProducts = 0;
    long totalCards = 0;
    for (Category cat : cats) {
      List<ProductView> catProducts = byCat.getOrDefault(cat.id(), List.of());
      if (catProducts.isEmpty()) continue;
      List<ProductView> cards = grouped ? collapseSeries(catProducts) : catProducts;
      cards = new ArrayList<>(cards);
      cards.sort(Comparator.comparingInt(ProductView::sortOrder).thenComparingLong(ProductView::id));
      totalProducts += catProducts.size();
      totalCards += cards.size();
      shelves.add(new Shelf(cat, catProducts.size(), cards.size(), List.copyOf(cards)));
    }
    return new ShelvesResponse(totalProducts, totalCards, List.copyOf(shelves));
  }

  @Transactional
  public ProductView save(Long id, ProductInput p) {
    var stocks = new HashMap<String, Integer>();
    for (var sku : p.skus()) {
      if (stocks.putIfAbsent(sku.name(), sku.stock()) != null) {
        throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "规格名称不能重复");
      }
    }
    if (p.formFields() != null && p.formFields().stream().map(FormField::key).distinct().count() != p.formFields().size()) {
      throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "商品表单字段不能重复");
    }
    if (
      p
        .skus()
        .stream()
        .anyMatch(
          s ->
            (p.pricingType() == Pricing.FREE && s.price().signum() != 0) ||
            (p.pricingType() == Pricing.FIXED && s.price().signum() == 0)
        )
    ) throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "免费规格价格须为零，固定售价须大于零");
    boolean featured = Boolean.TRUE.equals(p.featured());
    int sortOrder = p.sortOrder() == null ? 100 : p.sortOrder();
    String fulfillmentTag = p.fulfillmentTag() != null
      ? p.fulfillmentTag().name()
      : (p.sourceType() == Source.SELF || p.pricingType() == Pricing.CUSTOM ? "CUSTOM" : "ACCOUNT");
    String groupKey = blankToNull(p.groupKey());
    String groupTitle = blankToNull(p.groupTitle());
    String variantLabel = blankToNull(p.variantLabel());
    boolean taxonomyLocked = p.taxonomyLocked() != null ? p.taxonomyLocked() : (id != null);

    if (id == null) {
      String extraConfig = mergeExtraConfig(null, p);
      id = db.insert(
        p,
        featured,
        extraConfig,
        sortOrder,
        fulfillmentTag,
        groupKey,
        groupTitle,
        variantLabel,
        taxonomyLocked
      );
    } else {
      String existingExtra = db.findExtraConfig(id);
      if (existingExtra == null) throw missing();
      String extraConfig = mergeExtraConfig(existingExtra, p);
      db.lockSkus(id);
      if (db.reservedSkus(id).stream().anyMatch(s -> stocks.getOrDefault(s.name(), 0) < s.quantity())) {
        throw new ResponseStatusException(HttpStatus.CONFLICT, "规格仍有待支付订单，库存不能低于预留数量");
      }
      db.update(
        id,
        p,
        featured,
        extraConfig,
        sortOrder,
        fulfillmentTag,
        groupKey,
        groupTitle,
        variantLabel,
        taxonomyLocked
      );
      db.removeSkus(id, p.skus().stream().map(Sku::name).toList());
      db.clearImages(id);
    }
    for (int i = 0; i < p.skus().size(); i++) db.addSku(id, p.skus().get(i), i);
    for (int i = 0; i < p.images().size(); i++) db.addImage(id, i, p.images().get(i));
    cache.evictAll();
    return one(p.slug(), "", true);
  }

  private static String blankToNull(String value) {
    if (value == null) return null;
    String trimmed = value.trim();
    return trimmed.isEmpty() ? null : trimmed;
  }

  static ResponseStatusException missing() {
    return new ResponseStatusException(HttpStatus.NOT_FOUND, "记录不存在或已下架");
  }
}

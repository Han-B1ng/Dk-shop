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
import java.util.HashMap;
import java.util.List;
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

  private ExtraUi parseExtraUi(String raw) {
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
      JsonNode fieldNode = root.get("formFields");
      if (fieldNode != null && fieldNode.isArray()) {
        try {
          fields = json.convertValue(fieldNode, FORM_FIELDS_TYPE);
          if (fields == null) fields = List.of();
        } catch (IllegalArgumentException ignored) {
          fields = List.of();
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

  private ProductView view(Row p, List<Sku> skus, List<String> images) {
    String reason = reason(p, skus);
    ExtraUi extra = parseExtraUi(p.extraConfig());
    return new ProductView(
      p.id(),
      p.categoryId(),
      p.slug(),
      p.title(),
      p.summary(),
      p.iconText(),
      p.coverImage(),
      p.deliveryNote(),
      p.description(),
      p.sourceType(),
      p.pricingType(),
      p.deliveryType(),
      p.status(),
      skus,
      images,
      p.favorite(),
      p.featured(),
      extra.attributes(),
      extra.formFields(),
      p.priceSyncedAt(),
      reason == null,
      reason
    );
  }

  private List<ProductView> views(List<Row> rows, boolean admin) {
    if (rows.isEmpty()) return List.of();
    var ids = rows.stream().map(Row::id).toList();
    var skus = db
      .skus(ids, admin)
      .stream()
      .collect(
        groupingBy(SkuRow::productId, mapping(s -> new Sku(s.name(), s.price(), s.stock()), toList()))
      );
    var images = db
      .images(ids)
      .stream()
      .collect(groupingBy(ImageRow::productId, mapping(ImageRow::url, toList())));
    return rows
      .stream()
      .map(row -> view(row, skus.getOrDefault(row.id(), List.of()), images.getOrDefault(row.id(), List.of())))
      .toList();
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
    return views(List.of(row), admin).getFirst();
  }

  public Page list(
    boolean admin,
    String username,
    boolean favorites,
    String category,
    String q,
    Delivery delivery,
    boolean services,
    boolean featured,
    Sort sort,
    int page,
    int size
  ) {
    String trimmedQuery = q.trim();
    if (!admin && !favorites && (username == null || username.isEmpty())) {
      var key = new CatalogCache.ListKey(category, trimmedQuery, delivery, services, featured, sort, page, size);
      return cache.page(key, () -> loadList(false, "", false, category, trimmedQuery, delivery, services, featured, sort, page, size));
    }
    return loadList(admin, username, favorites, category, trimmedQuery, delivery, services, featured, sort, page, size);
  }

  private Page loadList(
    boolean admin,
    String username,
    boolean favorites,
    String category,
    String trimmedQuery,
    Delivery delivery,
    boolean services,
    boolean featured,
    Sort sort,
    int page,
    int size
  ) {
    var filter = new CatalogMapper.Filter(
      admin,
      username,
      favorites,
      category,
      trimmedQuery,
      delivery,
      services,
      featured,
      sort,
      (page - 1) * size,
      size
    );
    return new Page(views(db.list(filter), admin), db.count(filter), page, size);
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
    if (id == null) {
      String extraConfig = mergeExtraConfig(null, p);
      id = db.insert(p, featured, extraConfig);
    } else {
      String existingExtra = db.findExtraConfig(id);
      if (existingExtra == null) throw missing();
      String extraConfig = mergeExtraConfig(existingExtra, p);
      db.lockSkus(id);
      if (db.reservedSkus(id).stream().anyMatch(s -> stocks.getOrDefault(s.name(), 0) < s.quantity())) {
        throw new ResponseStatusException(HttpStatus.CONFLICT, "规格仍有待支付订单，库存不能低于预留数量");
      }
      db.update(id, p, featured, extraConfig);
      db.removeSkus(id, p.skus().stream().map(Sku::name).toList());
      db.clearImages(id);
    }
    for (int i = 0; i < p.skus().size(); i++) db.addSku(id, p.skus().get(i), i);
    for (int i = 0; i < p.images().size(); i++) db.addImage(id, i, p.images().get(i));
    cache.evictAll();
    return one(p.slug(), "", true);
  }

  static ResponseStatusException missing() {
    return new ResponseStatusException(HttpStatus.NOT_FOUND, "记录不存在或已下架");
  }
}

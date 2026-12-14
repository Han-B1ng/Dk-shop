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
import java.util.List;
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

  Catalog(CatalogMapper db, SupplierAdapter supplier, ObjectMapper json) {
    this.db = db;
    this.supplier = supplier;
    this.json = json;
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
    if (p.pricingType() == Pricing.COST_PLUS) return "暂未开放购买";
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

  private List<ProductView> views(List<Row> rows) {
    if (rows.isEmpty()) return List.of();
    var ids = rows.stream().map(Row::id).toList();
    var skus = db
      .skus(ids)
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
    var row = db.find(slug, username, admin);
    if (row == null) throw missing();
    return views(List.of(row)).getFirst();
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
    var filter = new CatalogMapper.Filter(
      admin,
      username,
      favorites,
      category,
      q.trim(),
      delivery,
      services,
      featured,
      sort,
      (page - 1) * size,
      size
    );
    return new Page(views(db.list(filter)), db.count(filter), page, size);
  }

  @Transactional
  public ProductView save(Long id, ProductInput p) {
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
      String extraConfig = mergeExtraConfig(existingExtra, p);
      if (db.update(id, p, featured, extraConfig) == 0) throw missing();
      db.clearSkus(id);
      db.clearImages(id);
    }
    for (var sku : p.skus()) db.addSku(id, sku);
    for (int i = 0; i < p.images().size(); i++) db.addImage(id, i, p.images().get(i));
    return one(p.slug(), "", true);
  }

  static ResponseStatusException missing() {
    return new ResponseStatusException(HttpStatus.NOT_FOUND, "记录不存在或已下架");
  }
}

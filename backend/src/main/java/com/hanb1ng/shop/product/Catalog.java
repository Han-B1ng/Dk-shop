package com.hanb1ng.shop.product;

import static com.hanb1ng.shop.product.CatalogMapper.*;
import static com.hanb1ng.shop.product.Models.*;
import static java.util.stream.Collectors.*;

import com.hanb1ng.shop.supplier.SupplierAdapter;
import java.util.List;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

@Service
@Transactional(readOnly = true)
class Catalog {

  private final CatalogMapper db;
  private final SupplierAdapter supplier;

  Catalog(CatalogMapper db, SupplierAdapter supplier) {
    this.db = db;
    this.supplier = supplier;
  }

  String reason(Row p, List<Sku> skus) {
    if (p.status() != Status.PUBLISHED) return "商品未上架";
    if (
      p.pricingType() == Pricing.CUSTOM || p.deliveryType() == Delivery.CONTACT
    ) return "请私信确认需求与报价";
    if (p.sourceType() == Source.SUPPLIER) {
      try {
        if (!supplier.available(p.id())) return "该商品暂未开放直购，欢迎私信咨询";
      } catch (RuntimeException e) {
        return "该商品暂未开放直购，欢迎私信咨询";
      }
    }
    if (p.pricingType() == Pricing.COST_PLUS) return "暂未开放购买";
    if (skus.isEmpty()) return "暂无可选规格";
    if (skus.stream().noneMatch(s -> s.stock() > 0)) return "库存不足";
    return null;
  }

  private ProductView view(Row p, List<Sku> skus, List<String> images) {
    String reason = reason(p, skus);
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
    if (id == null) {
      id = db.insert(p);
    } else {
      if (db.update(id, p) == 0) throw missing();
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

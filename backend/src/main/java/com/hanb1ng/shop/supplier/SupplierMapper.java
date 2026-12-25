package com.hanb1ng.shop.supplier;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import org.apache.ibatis.annotations.*;

@Mapper
interface SupplierMapper {
  record SupplierProductRow(
    long id,
    String supplierCode,
    String externalId,
    Long productId,
    String rawName,
    String productKind,
    BigDecimal referencePrice,
    boolean remoteActive,
    Instant syncedAt,
    String productSlug
  ) {}

  @Insert(
    "insert into api_logs(operation,status_code,details) values(#{operation},#{statusCode},cast(#{details} as jsonb))"
  )
  void logApi(
    @Param("operation") String operation,
    @Param("statusCode") Integer statusCode,
    @Param("details") String details
  );

  @Select(
    """
    select sp.id,sp.supplier_code,sp.external_id,sp.product_id,sp.raw_name,sp.product_kind,
           sp.reference_price,sp.remote_active,sp.synced_at,p.slug as product_slug
    from supplier_products sp
    left join products p on p.id = sp.product_id
    where sp.product_id = #{productId}
    limit 1
    """
  )
  SupplierProductRow findByProductId(long productId);

  @Select(
    """
    select sp.id,sp.supplier_code,sp.external_id,sp.product_id,sp.raw_name,sp.product_kind,
           sp.reference_price,sp.remote_active,sp.synced_at,p.slug as product_slug
    from supplier_products sp
    left join products p on p.id = sp.product_id
    where sp.supplier_code = #{supplierCode}
    order by sp.id
    """
  )
  List<SupplierProductRow> findAllBySupplier(String supplierCode);

  @Select("select count(*) from supplier_products where supplier_code = #{supplierCode}")
  long countBySupplier(String supplierCode);

  @Select(
    "select count(*) from supplier_products where supplier_code = #{supplierCode} and remote_active = true"
  )
  long countActiveBySupplier(String supplierCode);

  @Select("select max(synced_at) from supplier_products where supplier_code = #{supplierCode}")
  Instant lastSyncedAt(String supplierCode);

  @Select("select id from categories where slug = #{slug}")
  Long findCategoryIdBySlug(String slug);

  @Select("select id from products where slug = #{slug}")
  Long findProductIdBySlug(String slug);

  @Select("select id from products where id=#{id} for no key update")
  Long lockProduct(long id);

  @Select("select taxonomy_locked from products where id=#{id}")
  Boolean isTaxonomyLocked(long id);

  @Update(
    """
    update products
    set title = #{title},
        summary = #{summary},
        delivery_note = #{deliveryNote},
        category_id = #{categoryId},
        sort_order = #{sortOrder},
        fulfillment_tag = #{fulfillmentTag},
        group_key = #{groupKey},
        group_title = #{groupTitle},
        variant_label = #{variantLabel}
    where id = #{id} and taxonomy_locked = false
    """
  )
  int updateUnlockedTaxonomy(
    @Param("id") long id,
    @Param("title") String title,
    @Param("summary") String summary,
    @Param("deliveryNote") String deliveryNote,
    @Param("categoryId") long categoryId,
    @Param("sortOrder") int sortOrder,
    @Param("fulfillmentTag") String fulfillmentTag,
    @Param("groupKey") String groupKey,
    @Param("groupTitle") String groupTitle,
    @Param("variantLabel") String variantLabel
  );

  @Select(
    affectData = true,
    value = """
    insert into products(
      category_id,slug,title,summary,icon_text,cover_image,delivery_note,description,
      extra_config,source_type,pricing_type,delivery_type,status,featured,price_rule_mode,price_rule_value,
      sort_order,fulfillment_tag,group_key,group_title,variant_label,taxonomy_locked
    ) values(
      #{categoryId},#{slug},#{title},#{summary},#{iconText},#{coverImage},#{deliveryNote},#{description},
      cast(#{extraConfig} as jsonb),'SUPPLIER','COST_PLUS','API','PUBLISHED',#{featured},#{priceRuleMode},#{priceRuleValue},
      #{sortOrder},#{fulfillmentTag},#{groupKey},#{groupTitle},#{variantLabel},false
    ) returning id
    """
  )
  long insertSupplierProduct(
    @Param("categoryId") long categoryId,
    @Param("slug") String slug,
    @Param("title") String title,
    @Param("summary") String summary,
    @Param("iconText") String iconText,
    @Param("coverImage") String coverImage,
    @Param("deliveryNote") String deliveryNote,
    @Param("description") String description,
    @Param("extraConfig") String extraConfig,
    @Param("featured") boolean featured,
    @Param("priceRuleMode") String priceRuleMode,
    @Param("priceRuleValue") BigDecimal priceRuleValue,
    @Param("sortOrder") int sortOrder,
    @Param("fulfillmentTag") String fulfillmentTag,
    @Param("groupKey") String groupKey,
    @Param("groupTitle") String groupTitle,
    @Param("variantLabel") String variantLabel
  );

  @Insert(
    "insert into product_skus(product_id,name,base_price,price,stock) values(#{productId},#{name},#{basePrice},#{price},#{stock})"
  )
  void insertSku(
    @Param("productId") long productId,
    @Param("name") String name,
    @Param("basePrice") BigDecimal basePrice,
    @Param("price") BigDecimal price,
    @Param("stock") int stock
  );

  @Select("select count(*) from product_skus where product_id = #{productId}")
  int countSkus(long productId);

  @Insert(
    """
    insert into supplier_products(
      supplier_code,external_id,product_id,raw_name,product_kind,reference_price,remote_active,synced_at
    ) values(
      #{supplierCode},#{externalId},#{productId},#{rawName},#{productKind},#{referencePrice},#{remoteActive},#{syncedAt}
    )
    on conflict (supplier_code, external_id) do update set
      product_id = coalesce(excluded.product_id, supplier_products.product_id),
      raw_name = excluded.raw_name,
      product_kind = excluded.product_kind,
      reference_price = excluded.reference_price,
      remote_active = excluded.remote_active,
      synced_at = excluded.synced_at
    """
  )
  void upsertSupplierProduct(
    @Param("supplierCode") String supplierCode,
    @Param("externalId") String externalId,
    @Param("productId") Long productId,
    @Param("rawName") String rawName,
    @Param("productKind") String productKind,
    @Param("referencePrice") BigDecimal referencePrice,
    @Param("remoteActive") boolean remoteActive,
    @Param("syncedAt") Instant syncedAt
  );

  @Update(
    """
    update supplier_products
    set remote_active = false, synced_at = #{syncedAt}
    where supplier_code = #{supplierCode} and external_id = #{externalId}
    """
  )
  int markInactive(
    @Param("supplierCode") String supplierCode,
    @Param("externalId") String externalId,
    @Param("syncedAt") Instant syncedAt
  );
}

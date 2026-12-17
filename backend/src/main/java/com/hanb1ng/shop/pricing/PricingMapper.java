package com.hanb1ng.shop.pricing;

import com.hanb1ng.shop.pricing.PricingModels.DefaultMarkupMode;
import com.hanb1ng.shop.pricing.PricingModels.PriceRuleMode;
import com.hanb1ng.shop.pricing.PricingModels.PricingSettings;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import org.apache.ibatis.annotations.*;

@Mapper
public interface PricingMapper {

  record ProductPricingRow(
    long productId,
    String slug,
    String title,
    String status,
    boolean featured,
    BigDecimal referencePrice,
    PriceRuleMode priceRuleMode,
    BigDecimal priceRuleValue
  ) {}

  record SkuPricingRow(
    long id,
    long productId,
    String name,
    BigDecimal basePrice,
    PriceRuleMode priceRuleMode,
    BigDecimal priceRuleValue,
    BigDecimal price
  ) {}

  @Select("select default_mode, default_value, min_markup, updated_at from pricing_settings where id = 1")
  PricingSettings findSettings();

  @Update(
    """
    update pricing_settings
    set default_mode = #{defaultMode},
        default_value = #{defaultValue},
        min_markup = #{minMarkup},
        updated_at = #{updatedAt}
    where id = 1
    """
  )
  int updateSettings(
    @Param("defaultMode") DefaultMarkupMode defaultMode,
    @Param("defaultValue") BigDecimal defaultValue,
    @Param("minMarkup") BigDecimal minMarkup,
    @Param("updatedAt") Instant updatedAt
  );

  @Select(
    """
    select p.id as product_id, p.slug, p.title, p.status, p.featured,
           coalesce(sp.reference_price, (select min(coalesce(s.base_price, s.price)) from product_skus s where s.product_id = p.id), 0) as reference_price,
           p.price_rule_mode, p.price_rule_value
    from products p
    left join supplier_products sp on sp.product_id = p.id
    where p.source_type = 'SUPPLIER'
      and (#{q} = '' or strpos(lower(p.title || ' ' || p.slug), lower(#{q})) > 0)
    order by (p.slug = 'chatgpt-plus') desc, p.featured desc, p.id desc
    """
  )
  List<ProductPricingRow> listSupplierProducts(@Param("q") String q);

  @Select(
    """
    select p.id as product_id, p.slug, p.title, p.status, p.featured,
           coalesce(sp.reference_price, (select min(coalesce(s.base_price, s.price)) from product_skus s where s.product_id = p.id), 0) as reference_price,
           p.price_rule_mode, p.price_rule_value
    from products p
    left join supplier_products sp on sp.product_id = p.id
    where p.id = #{productId} and p.source_type = 'SUPPLIER'
    """
  )
  ProductPricingRow findSupplierProduct(long productId);

  @Select("select id from products where id = #{productId} and source_type = 'SUPPLIER' for no key update")
  Long lockSupplierProduct(long productId);

  @Select(
    """
    <script>
    select id, product_id, name, coalesce(base_price, price) as base_price,
           price_rule_mode, price_rule_value, price
    from product_skus
    where product_id in
      <foreach collection="productIds" item="id" open="(" separator="," close=")">#{id}</foreach>
    order by position_index, id
    </script>
    """
  )
  List<SkuPricingRow> findSkusByProductIds(@Param("productIds") List<Long> productIds);

  @Select(
    """
    select id, product_id, name, coalesce(base_price, price) as base_price,
           price_rule_mode, price_rule_value, price
    from product_skus
    where product_id = #{productId}
    order by position_index, id
    """
  )
  List<SkuPricingRow> findSkusByProductId(long productId);

  @Update(
    """
    update products
    set price_rule_mode = #{ruleMode},
        price_rule_value = #{ruleValue}
    where id = #{productId}
    """
  )
  int updateProductRule(
    @Param("productId") long productId,
    @Param("ruleMode") PriceRuleMode ruleMode,
    @Param("ruleValue") BigDecimal ruleValue
  );

  @Update(
    """
    update product_skus
    set price_rule_mode = #{ruleMode},
        price_rule_value = #{ruleValue}
    where id = #{skuId} and product_id = #{productId}
    """
  )
  int updateSkuRule(
    @Param("productId") long productId,
    @Param("skuId") long skuId,
    @Param("ruleMode") PriceRuleMode ruleMode,
    @Param("ruleValue") BigDecimal ruleValue
  );

  @Update(
    """
    update product_skus
    set price_rule_mode = 'INHERIT',
        price_rule_value = null
    where product_id = #{productId}
    """
  )
  int resetSkuRules(long productId);

  @Update("update product_skus set price = #{price} where id = #{skuId}")
  int updateSkuPrice(@Param("skuId") long skuId, @Param("price") BigDecimal price);

  @Update(
    """
    update product_skus
    set base_price = #{basePrice}
    where id = (select id from product_skus where product_id = #{productId} order by position_index, id limit 1)
    """
  )
  int updateDefaultSkuBasePrice(@Param("productId") long productId, @Param("basePrice") BigDecimal basePrice);

  @Update(
    """
    update product_skus
    set base_price = #{basePrice}
    where product_id = #{productId} and base_price is null
    """
  )
  int fillNullSkuBasePrice(@Param("productId") long productId, @Param("basePrice") BigDecimal basePrice);

  @Select(
    """
    select exists (
      select 1
      from product_skus s
      join products p on p.id = s.product_id
      left join supplier_products sp on sp.product_id = p.id
      where p.id = #{productId}
        and p.source_type = 'SUPPLIER'
        and s.price < coalesce(s.base_price, sp.reference_price, 0)
    )
    """
  )
  boolean hasCostInversion(long productId);
}

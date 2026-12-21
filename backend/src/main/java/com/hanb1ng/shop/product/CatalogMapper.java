package com.hanb1ng.shop.product;

import static com.hanb1ng.shop.product.Models.*;

import java.util.List;
import org.apache.ibatis.annotations.*;

@Mapper
interface CatalogMapper {
  @Select("select id,name,slug,sort_order,subtitle from categories order by sort_order asc, id asc")
  List<Category> categories();

  @Insert(
    "insert into categories(name,slug,sort_order,subtitle) values(#{name},#{slug},coalesce(#{sortOrder},100),#{subtitle})"
  )
  void createCategory(CategoryInput input);

  @Update(
    "update categories set name=#{c.name},slug=#{c.slug},sort_order=coalesce(#{c.sortOrder},sort_order),subtitle=#{c.subtitle} where id=#{id}"
  )
  int updateCategory(@Param("id") long id, @Param("c") CategoryInput c);

  @Delete("delete from categories where id=#{id}")
  int deleteCategory(long id);

  @Select("select name,announcement,telegram,homepage,wechat,email from site_config where id=1")
  Site site();

  @Update(
    "update site_config set name=#{name},announcement=#{announcement},telegram=#{telegram},homepage=#{homepage},wechat=#{wechat},email=#{email} where id=1"
  )
  void saveSite(Site site);

  record Filter(
    boolean admin,
    String username,
    boolean favorites,
    String category,
    String q,
    Delivery delivery,
    FulfillmentTag fulfillment,
    boolean services,
    boolean featured,
    Sort sort,
    int offset,
    int size
  ) {}

  String FIELDS = """
  select p.id,p.category_id,p.slug,p.title,p.summary,p.icon_text,p.cover_image,p.delivery_note,p.description,
  p.extra_config::text as extra_config,p.source_type,p.pricing_type,p.delivery_type,p.status,
  p.featured,p.sort_order,p.fulfillment_tag,p.group_key,p.group_title,p.variant_label,p.taxonomy_locked,
  sp.synced_at as price_synced_at,(f.product_id is not null) as favorite
  """;
  String FROM = """
  from products p join categories c on c.id=p.category_id
  left join supplier_products sp on sp.product_id=p.id
  left join favorites f on f.product_id=p.id and f.user_id=(select id from users where username=#{username})
  """;
  String FILTER =
    FROM +
    """
    where (#{admin} or p.status='PUBLISHED')
    and (not #{favorites} or f.product_id is not null)
    and (#{category}='' or c.slug=#{category})
    and (cast(#{delivery} as text) is null or p.delivery_type=#{delivery})
    and (cast(#{fulfillment} as text) is null or p.fulfillment_tag=#{fulfillment})
    and (not #{services} or (p.source_type='SELF' and (p.pricing_type='CUSTOM' or p.delivery_type='MANUAL')))
    and (not #{featured} or p.featured)
    and strpos(lower(p.title || ' ' || p.summary || ' ' || coalesce(p.group_title,'') || ' ' || coalesce(p.variant_label,'')),lower(#{q}))>0
    """;

  @Select("select count(*) " + FILTER)
  long count(Filter filter);

  @Select(
    FIELDS +
      FILTER +
      """
      order by
      case when #{sort}='price_asc' then (select min(price) from product_skus where product_id=p.id) end asc nulls last,
      case when #{sort}='price_desc' then (select min(price) from product_skus where product_id=p.id) end desc nulls last,
      case when #{sort}='priority' then p.sort_order end asc,
      p.id desc limit #{size} offset #{offset}
      """
  )
  List<Row> list(Filter filter);

  @Select(
    FIELDS +
      FILTER +
      " order by c.sort_order asc, p.sort_order asc, p.id asc"
  )
  List<Row> listAll(Filter filter);

  @Select(FIELDS + FROM + " where p.slug=#{slug} and (#{admin} or p.status='PUBLISHED')")
  Row find(String slug, String username, boolean admin);

  @Select(
    FIELDS +
      FROM +
      " where p.group_key=#{groupKey} and p.status='PUBLISHED' order by p.sort_order asc, p.id asc"
  )
  List<Row> findSiblings(@Param("groupKey") String groupKey, @Param("username") String username);

  record SkuRow(long productId, String name, java.math.BigDecimal price, int stock) {}

  record ImageRow(long productId, String url) {}

  String IDS = "<foreach collection='ids' item='id' open='(' separator=',' close=')'>#{id}</foreach>";

  @Select(
    """
    <script>
    select s.product_id,s.name,s.price,
      case when #{admin} then s.stock else least(
        greatest(s.stock-(select count(*) from shop_orders o where o.reserved_sku_id=s.id),0),
        case when p.delivery_type='LICENSE_KEY' then
          (select count(*) from test_license_codes c where c.sku_id=s.id and c.order_no is null)
          else s.stock end
      )::int end as stock
    from product_skus s join products p on p.id=s.product_id where s.product_id in
    """ +
      IDS +
      " order by s.position_index,s.id</script>"
  )
  // Reservations are written via JDBC, outside MyBatis' session cache.
  @Options(flushCache = Options.FlushCachePolicy.TRUE, useCache = false)
  List<SkuRow> skus(@Param("ids") List<Long> ids, @Param("admin") boolean admin);

  @Select(
    "<script>select product_id,url from product_images where product_id in " +
      IDS +
      " order by product_id,position_index</script>"
  )
  List<ImageRow> images(@Param("ids") List<Long> ids);

  @Select("select extra_config::text from products where id=#{id} for no key update")
  String findExtraConfig(long id);

  @Select(
    affectData = true,
    value = """
    insert into products(
      category_id,slug,title,summary,icon_text,cover_image,delivery_note,description,extra_config,
      source_type,pricing_type,delivery_type,status,featured,
      sort_order,fulfillment_tag,group_key,group_title,variant_label,taxonomy_locked
    ) values(
      #{p.categoryId},#{p.slug},#{p.title},#{p.summary},#{p.iconText},#{p.coverImage},#{p.deliveryNote},#{p.description},cast(#{extraConfig} as jsonb),
      #{p.sourceType},#{p.pricingType},#{p.deliveryType},#{p.status},#{featured},
      #{sortOrder},#{fulfillmentTag},#{groupKey},#{groupTitle},#{variantLabel},#{taxonomyLocked}
    )
    returning id
    """
  )
  long insert(
    @Param("p") ProductInput p,
    @Param("featured") boolean featured,
    @Param("extraConfig") String extraConfig,
    @Param("sortOrder") int sortOrder,
    @Param("fulfillmentTag") String fulfillmentTag,
    @Param("groupKey") String groupKey,
    @Param("groupTitle") String groupTitle,
    @Param("variantLabel") String variantLabel,
    @Param("taxonomyLocked") boolean taxonomyLocked
  );

  @Update(
    """
    update products set category_id=#{p.categoryId},slug=#{p.slug},title=#{p.title},summary=#{p.summary},icon_text=#{p.iconText},
    cover_image=#{p.coverImage},delivery_note=#{p.deliveryNote},description=#{p.description},extra_config=cast(#{extraConfig} as jsonb),
    source_type=#{p.sourceType},pricing_type=#{p.pricingType},delivery_type=#{p.deliveryType},status=#{p.status},featured=#{featured},
    sort_order=#{sortOrder},fulfillment_tag=#{fulfillmentTag},group_key=#{groupKey},group_title=#{groupTitle},
    variant_label=#{variantLabel},taxonomy_locked=#{taxonomyLocked}
    where id=#{id}
    """
  )
  int update(
    @Param("id") long id,
    @Param("p") ProductInput p,
    @Param("featured") boolean featured,
    @Param("extraConfig") String extraConfig,
    @Param("sortOrder") int sortOrder,
    @Param("fulfillmentTag") String fulfillmentTag,
    @Param("groupKey") String groupKey,
    @Param("groupTitle") String groupTitle,
    @Param("variantLabel") String variantLabel,
    @Param("taxonomyLocked") boolean taxonomyLocked
  );

  @Delete("delete from products where id=#{id}")
  int delete(long id);

  @Select("select id from product_skus where product_id=#{id} order by id for no key update")
  List<Long> lockSkus(long id);

  record ReservedSku(String name, int quantity) {}

  @Select("""
    select s.name,count(o.order_no)::int as quantity
    from product_skus s join shop_orders o on o.reserved_sku_id=s.id
    where s.product_id=#{id} group by s.name
    """)
  List<ReservedSku> reservedSkus(long id);

  @Delete("""
    <script>
    delete from product_skus where product_id=#{id}
    <if test="!names.isEmpty()">
      and name not in
      <foreach collection="names" item="name" open="(" separator="," close=")">#{name}</foreach>
    </if>
    </script>
    """)
  void removeSkus(@Param("id") long id, @Param("names") List<String> names);

  @Delete("delete from product_images where product_id=#{id}")
  void clearImages(long id);

  @Insert(
    """
    insert into product_skus(product_id,name,price,stock,position_index)
    values(#{id},#{s.name},#{s.price},#{s.stock},#{position})
    on conflict (product_id,name) do update set
      price=excluded.price,stock=excluded.stock,position_index=excluded.position_index
    """
  )
  void addSku(long id, Sku s, int position);

  @Insert("insert into product_images(product_id,position_index,url) values(#{id},#{position},#{url})")
  void addImage(long id, int position, String url);

  @Insert(
    "insert into favorites(user_id,product_id) select id,#{id} from users where username=#{username} on conflict (user_id,product_id) do nothing"
  )
  void favorite(String username, long id);

  @Delete(
    "delete from favorites where product_id=#{id} and user_id=(select id from users where username=#{username})"
  )
  void unfavorite(String username, long id);
}

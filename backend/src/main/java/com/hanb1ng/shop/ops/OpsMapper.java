package com.hanb1ng.shop.ops;

import static com.hanb1ng.shop.ops.OpsModels.*;

import java.time.Instant;
import java.util.List;
import org.apache.ibatis.annotations.*;

@Mapper
public interface OpsMapper {
  record ServiceRequestRow(
    long id,
    String requestNo,
    Long userId,
    String username,
    String productSlug,
    String serviceTitle,
    String contactInfo,
    String budgetRange,
    String expectedTimeline,
    String detail,
    ServiceRequestStatus status,
    String adminReply,
    String internalNote,
    Instant createdAt,
    Instant updatedAt
  ) {}

  @Select("select id from users where username = lower(#{username})")
  Long findUserId(String username);

  @Select(
    affectData = true,
    value = """
    insert into service_requests(
      request_no, user_id, product_slug, service_title, contact_info,
      budget_range, expected_timeline, detail
    )
    values(
      #{requestNo}, #{userId}, #{productSlug}, #{serviceTitle}, #{contactInfo},
      #{budgetRange}, #{expectedTimeline}, #{detail}
    )
    returning id, request_no, user_id, null::varchar as username, product_slug, service_title,
      contact_info, budget_range, expected_timeline, detail, status, admin_reply, internal_note,
      created_at, updated_at
    """
  )
  @Options(flushCache = Options.FlushCachePolicy.TRUE, useCache = false)
  ServiceRequestRow insertServiceRequest(
    String requestNo,
    Long userId,
    String productSlug,
    String serviceTitle,
    String contactInfo,
    String budgetRange,
    String expectedTimeline,
    String detail
  );

  @Select("""
    select r.id, r.request_no, r.user_id, u.username, r.product_slug, r.service_title,
      r.contact_info, r.budget_range, r.expected_timeline, r.detail, r.status,
      r.admin_reply, r.internal_note, r.created_at, r.updated_at
    from service_requests r
    left join users u on u.id = r.user_id
    where r.request_no = #{requestNo}
    """)
  @Options(flushCache = Options.FlushCachePolicy.TRUE, useCache = false)
  ServiceRequestRow findByRequestNo(String requestNo);

  @Select("""
    select r.id, r.request_no, r.user_id, u.username, r.product_slug, r.service_title,
      r.contact_info, r.budget_range, r.expected_timeline, r.detail, r.status,
      r.admin_reply, r.internal_note, r.created_at, r.updated_at
    from service_requests r
    left join users u on u.id = r.user_id
    where r.id = #{id}
    """)
  @Options(flushCache = Options.FlushCachePolicy.TRUE, useCache = false)
  ServiceRequestRow findById(long id);

  @Select("""
    select r.id, r.request_no, r.user_id, u.username, r.product_slug, r.service_title,
      r.contact_info, r.budget_range, r.expected_timeline, r.detail, r.status,
      r.admin_reply, r.internal_note, r.created_at, r.updated_at
    from service_requests r
    left join users u on u.id = r.user_id
    where r.user_id = #{userId}
    order by r.created_at desc, r.id desc
    limit 50
    """)
  List<ServiceRequestRow> listByUser(long userId);

  @Select("""
    <script>
    select count(*)
    from service_requests r
    left join users u on u.id = r.user_id
    <where>
      <if test="status != null">and r.status = #{status}</if>
      <if test="q != null and q != ''">
        and (
          r.request_no ilike '%' || #{q} || '%'
          or r.service_title ilike '%' || #{q} || '%'
          or r.contact_info ilike '%' || #{q} || '%'
          or coalesce(u.username, '') ilike '%' || #{q} || '%'
        )
      </if>
    </where>
    </script>
    """)
  long countAdminServiceRequests(@Param("status") ServiceRequestStatus status, @Param("q") String q);

  @Select("""
    <script>
    select r.id, r.request_no, r.user_id, u.username, r.product_slug, r.service_title,
      r.contact_info, r.budget_range, r.expected_timeline, r.detail, r.status,
      r.admin_reply, r.internal_note, r.created_at, r.updated_at
    from service_requests r
    left join users u on u.id = r.user_id
    <where>
      <if test="status != null">and r.status = #{status}</if>
      <if test="q != null and q != ''">
        and (
          r.request_no ilike '%' || #{q} || '%'
          or r.service_title ilike '%' || #{q} || '%'
          or r.contact_info ilike '%' || #{q} || '%'
          or coalesce(u.username, '') ilike '%' || #{q} || '%'
        )
      </if>
    </where>
    order by r.created_at desc, r.id desc
    limit #{size} offset #{offset}
    </script>
    """)
  List<ServiceRequestRow> listAdminServiceRequests(
    @Param("status") ServiceRequestStatus status,
    @Param("q") String q,
    @Param("size") int size,
    @Param("offset") int offset
  );

  @Update("""
    update service_requests
    set status = #{status},
        admin_reply = #{adminReply},
        internal_note = #{internalNote},
        updated_at = CURRENT_TIMESTAMP
    where id = #{id}
    """)
  int updateServiceRequest(
    @Param("id") long id,
    @Param("status") ServiceRequestStatus status,
    @Param("adminReply") String adminReply,
    @Param("internalNote") String internalNote
  );

  // ---- Dashboard Aggregations ----

  @Select("""
    select
      count(*) as total,
      count(*) filter (where p.source_type = 'SELF' and (p.pricing_type = 'CUSTOM' or p.delivery_type = 'MANUAL')) as self_services,
      count(*) filter (where p.source_type = 'SUPPLIER' and p.fulfillment_tag <> 'RECHARGE') as ai_goods,
      count(*) filter (where p.source_type = 'SUPPLIER' and p.fulfillment_tag = 'RECHARGE') as recharge
    from products p
    join categories c on c.id = p.category_id
    where p.status = 'PUBLISHED'
    """)
  PublishedProductStats publishedProductStats();

  @Select("select count(*) from support_tickets where status in ('OPEN', 'IN_PROGRESS', 'WAITING_USER')")
  long countPendingTickets();

  @Select("select count(*) from service_requests where status in ('PENDING', 'QUOTED', 'IN_PROGRESS')")
  long countPendingServiceRequests();

  @Select("select count(*) from support_sessions where handoff_requested = true")
  long countHumanSupportSessions();

  @Select("""
    select p.id, p.slug, p.title,
      max(s.base_price) as base_price,
      min(s.price) as display_price
    from products p
    join product_skus s on s.product_id = p.id
    where p.status = 'PUBLISHED'
      and s.base_price is not null
      and s.base_price > s.price
    group by p.id, p.slug, p.title
    order by (max(s.base_price) - min(s.price)) desc, p.id desc
    limit 50
    """)
  List<InvertedProduct> findInvertedProducts();

  @Select("""
    select count(*)
    from products p
    join supplier_products sp on sp.product_id = p.id
    where p.status = 'PUBLISHED' and sp.remote_active = false
    """)
  long countOutOfStockSupplierProducts();

  @Select("select slug from products where status = 'PUBLISHED' order by featured desc, id desc")
  List<String> listPublishedSlugs();
}

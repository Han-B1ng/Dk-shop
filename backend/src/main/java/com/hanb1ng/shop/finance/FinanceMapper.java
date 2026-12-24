package com.hanb1ng.shop.finance;

import static com.hanb1ng.shop.finance.FinanceModels.*;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import org.apache.ibatis.annotations.*;

@Mapper
public interface FinanceMapper {
  record FinanceRecordRow(
    long id,
    String recordNo,
    LocalDate recordDate,
    RecordType recordType,
    FinanceCategory category,
    String title,
    String productSlug,
    String customerContact,
    BigDecimal revenueAmount,
    BigDecimal costAmount,
    BigDecimal feeAmount,
    BigDecimal netProfit,
    PaymentMethod paymentMethod,
    String note,
    Instant createdAt,
    Instant updatedAt
  ) {}

  record PeriodAggRow(
    long orderCount,
    BigDecimal revenue,
    BigDecimal cost,
    BigDecimal fee,
    BigDecimal refund,
    BigDecimal expense,
    BigDecimal netProfit
  ) {}

  record MonthAggRow(
    String month,
    long orderCount,
    BigDecimal revenue,
    BigDecimal cost,
    BigDecimal fee,
    BigDecimal refund,
    BigDecimal expense,
    BigDecimal netProfit
  ) {}

  record CategoryAggRow(
    FinanceCategory category,
    long cnt,
    BigDecimal revenue,
    BigDecimal netProfit
  ) {}

  record ProductPresetRow(
    long productId,
    String slug,
    String title,
    String sourceType,
    String pricingType,
    String deliveryType,
    String fulfillmentTag,
    BigDecimal displayPrice,
    BigDecimal referenceCost
  ) {}

  @Select(
    affectData = true,
    value = """
    insert into finance_records(
      record_no, record_date, record_type, category, title, product_slug,
      customer_contact, revenue_amount, cost_amount, fee_amount, net_profit,
      payment_method, note
    )
    values(
      #{recordNo}, #{recordDate}, #{recordType}, #{category}, #{title}, #{productSlug},
      #{customerContact}, #{revenueAmount}, #{costAmount}, #{feeAmount}, #{netProfit},
      #{paymentMethod}, #{note}
    )
    returning id, record_no, record_date, record_type, category, title, product_slug,
      customer_contact, revenue_amount, cost_amount, fee_amount, net_profit,
      payment_method, note, created_at, updated_at
    """
  )
  @Options(flushCache = Options.FlushCachePolicy.TRUE, useCache = false)
  FinanceRecordRow insertRecord(
    @Param("recordNo") String recordNo,
    @Param("recordDate") LocalDate recordDate,
    @Param("recordType") RecordType recordType,
    @Param("category") FinanceCategory category,
    @Param("title") String title,
    @Param("productSlug") String productSlug,
    @Param("customerContact") String customerContact,
    @Param("revenueAmount") BigDecimal revenueAmount,
    @Param("costAmount") BigDecimal costAmount,
    @Param("feeAmount") BigDecimal feeAmount,
    @Param("netProfit") BigDecimal netProfit,
    @Param("paymentMethod") PaymentMethod paymentMethod,
    @Param("note") String note
  );

  @Select("""
    select id, record_no, record_date, record_type, category, title, product_slug,
      customer_contact, revenue_amount, cost_amount, fee_amount, net_profit,
      payment_method, note, created_at, updated_at
    from finance_records
    where id = #{id}
    """)
  @Options(flushCache = Options.FlushCachePolicy.TRUE, useCache = false)
  FinanceRecordRow findById(@Param("id") long id);

  @Update("""
    update finance_records
    set record_date = #{recordDate},
        record_type = #{recordType},
        category = #{category},
        title = #{title},
        product_slug = #{productSlug},
        customer_contact = #{customerContact},
        revenue_amount = #{revenueAmount},
        cost_amount = #{costAmount},
        fee_amount = #{feeAmount},
        net_profit = #{netProfit},
        payment_method = #{paymentMethod},
        note = #{note},
        updated_at = CURRENT_TIMESTAMP
    where id = #{id}
    """)
  int updateRecord(
    @Param("id") long id,
    @Param("recordDate") LocalDate recordDate,
    @Param("recordType") RecordType recordType,
    @Param("category") FinanceCategory category,
    @Param("title") String title,
    @Param("productSlug") String productSlug,
    @Param("customerContact") String customerContact,
    @Param("revenueAmount") BigDecimal revenueAmount,
    @Param("costAmount") BigDecimal costAmount,
    @Param("feeAmount") BigDecimal feeAmount,
    @Param("netProfit") BigDecimal netProfit,
    @Param("paymentMethod") PaymentMethod paymentMethod,
    @Param("note") String note
  );

  @Delete("delete from finance_records where id = #{id}")
  int deleteRecord(@Param("id") long id);

  @Select("""
    <script>
    select count(*)
    from finance_records
    <where>
      <if test="fromDate != null">and record_date &gt;= #{fromDate}</if>
      <if test="toDate != null">and record_date &lt;= #{toDate}</if>
      <if test="type != null">and record_type = #{type}</if>
      <if test="category != null">and category = #{category}</if>
      <if test="q != null and q != ''">
        and (
          record_no ilike '%' || #{q} || '%'
          or title ilike '%' || #{q} || '%'
          or coalesce(product_slug, '') ilike '%' || #{q} || '%'
          or coalesce(customer_contact, '') ilike '%' || #{q} || '%'
          or coalesce(note, '') ilike '%' || #{q} || '%'
        )
      </if>
    </where>
    </script>
    """)
  long countRecords(
    @Param("fromDate") LocalDate fromDate,
    @Param("toDate") LocalDate toDate,
    @Param("type") RecordType type,
    @Param("category") FinanceCategory category,
    @Param("q") String q
  );

  @Select("""
    <script>
    select id, record_no, record_date, record_type, category, title, product_slug,
      customer_contact, revenue_amount, cost_amount, fee_amount, net_profit,
      payment_method, note, created_at, updated_at
    from finance_records
    <where>
      <if test="fromDate != null">and record_date &gt;= #{fromDate}</if>
      <if test="toDate != null">and record_date &lt;= #{toDate}</if>
      <if test="type != null">and record_type = #{type}</if>
      <if test="category != null">and category = #{category}</if>
      <if test="q != null and q != ''">
        and (
          record_no ilike '%' || #{q} || '%'
          or title ilike '%' || #{q} || '%'
          or coalesce(product_slug, '') ilike '%' || #{q} || '%'
          or coalesce(customer_contact, '') ilike '%' || #{q} || '%'
          or coalesce(note, '') ilike '%' || #{q} || '%'
        )
      </if>
    </where>
    order by record_date desc, id desc
    limit #{size} offset #{offset}
    </script>
    """)
  List<FinanceRecordRow> listRecords(
    @Param("fromDate") LocalDate fromDate,
    @Param("toDate") LocalDate toDate,
    @Param("type") RecordType type,
    @Param("category") FinanceCategory category,
    @Param("q") String q,
    @Param("size") int size,
    @Param("offset") int offset
  );

  @Select("""
    <script>
    select
      count(*) filter (where record_type = 'SALE_INCOME') as order_count,
      coalesce(sum(revenue_amount) filter (where record_type = 'SALE_INCOME'), 0) as revenue,
      coalesce(sum(cost_amount) filter (where record_type = 'SALE_INCOME'), 0) as cost,
      coalesce(sum(fee_amount) filter (where record_type = 'SALE_INCOME'), 0) as fee,
      coalesce(sum(revenue_amount + cost_amount + fee_amount) filter (where record_type = 'REFUND'), 0) as refund,
      coalesce(sum(revenue_amount + cost_amount + fee_amount) filter (where record_type = 'EXPENSE'), 0) as expense,
      coalesce(sum(net_profit), 0) as net_profit
    from finance_records
    <where>
      <if test="fromDate != null">and record_date &gt;= #{fromDate}</if>
      <if test="toDate != null">and record_date &lt;= #{toDate}</if>
    </where>
    </script>
    """)
  PeriodAggRow aggregatePeriod(@Param("fromDate") LocalDate fromDate, @Param("toDate") LocalDate toDate);

  @Select("""
    select
      to_char(record_date, 'YYYY-MM') as month,
      count(*) filter (where record_type = 'SALE_INCOME') as order_count,
      coalesce(sum(revenue_amount) filter (where record_type = 'SALE_INCOME'), 0) as revenue,
      coalesce(sum(cost_amount) filter (where record_type = 'SALE_INCOME'), 0) as cost,
      coalesce(sum(fee_amount) filter (where record_type = 'SALE_INCOME'), 0) as fee,
      coalesce(sum(revenue_amount + cost_amount + fee_amount) filter (where record_type = 'REFUND'), 0) as refund,
      coalesce(sum(revenue_amount + cost_amount + fee_amount) filter (where record_type = 'EXPENSE'), 0) as expense,
      coalesce(sum(net_profit), 0) as net_profit
    from finance_records
    where record_date >= #{fromDate}
    group by to_char(record_date, 'YYYY-MM')
    order by month desc
    """)
  List<MonthAggRow> aggregateMonthly(@Param("fromDate") LocalDate fromDate);

  @Select("""
    select
      category,
      count(*) as cnt,
      coalesce(sum(revenue_amount) filter (where record_type = 'SALE_INCOME'), 0) as revenue,
      coalesce(sum(net_profit), 0) as net_profit
    from finance_records
    group by category
    order by net_profit desc, category asc
    """)
  List<CategoryAggRow> aggregateByCategory();

  @Select("""
    select
      p.id as product_id,
      p.slug,
      p.title,
      p.source_type,
      p.pricing_type,
      p.delivery_type,
      p.fulfillment_tag,
      min(s.price) as display_price,
      min(s.base_price) as reference_cost
    from products p
    left join product_skus s on s.product_id = p.id
    where p.status = 'PUBLISHED'
    group by p.id, p.slug, p.title, p.source_type, p.pricing_type, p.delivery_type, p.fulfillment_tag
    order by p.featured desc, p.sort_order asc, p.id desc
    """)
  List<ProductPresetRow> listPublishedProductPresets();
}

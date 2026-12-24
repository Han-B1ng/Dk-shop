package com.hanb1ng.shop.analytics;

import static com.hanb1ng.shop.analytics.AnalyticsModels.*;

import java.time.LocalDate;
import java.util.List;
import org.apache.ibatis.annotations.*;

@Mapper
public interface AnalyticsMapper {
  record DateCountRow(LocalDate statDate, long cnt) {}
  record SourceCountRow(String sourceBucket, long cnt) {}

  @Insert("""
    insert into analytics_daily_pages(stat_date, route_key, source_bucket, pv)
    values(#{statDate}, #{routeKey}, #{sourceBucket}, 1)
    on conflict (stat_date, route_key, source_bucket)
    do update set pv = analytics_daily_pages.pv + 1
    """)
  void upsertDailyPage(
    @Param("statDate") LocalDate statDate,
    @Param("routeKey") String routeKey,
    @Param("sourceBucket") String sourceBucket
  );

  @Insert("""
    insert into analytics_daily_visitors(stat_date, visitor_hash, source_bucket)
    values(#{statDate}, #{visitorHash}, #{sourceBucket})
    on conflict (stat_date, visitor_hash) do nothing
    """)
  void insertDailyVisitor(
    @Param("statDate") LocalDate statDate,
    @Param("visitorHash") String visitorHash,
    @Param("sourceBucket") String sourceBucket
  );

  @Insert("""
    insert into analytics_daily_products(stat_date, product_slug, product_title, views, inquiry_clicks)
    values(#{statDate}, #{productSlug}, #{productTitle}, #{viewsDelta}, #{inquiryDelta})
    on conflict (stat_date, product_slug)
    do update set
      product_title = excluded.product_title,
      views = analytics_daily_products.views + excluded.views,
      inquiry_clicks = analytics_daily_products.inquiry_clicks + excluded.inquiry_clicks
    """)
  void upsertDailyProduct(
    @Param("statDate") LocalDate statDate,
    @Param("productSlug") String productSlug,
    @Param("productTitle") String productTitle,
    @Param("viewsDelta") long viewsDelta,
    @Param("inquiryDelta") long inquiryDelta
  );

  @Select("select coalesce(sum(pv), 0) from analytics_daily_pages where stat_date = #{statDate}")
  long sumPvOnDate(@Param("statDate") LocalDate statDate);

  @Select("select count(*) from analytics_daily_visitors where stat_date = #{statDate}")
  long countUvOnDate(@Param("statDate") LocalDate statDate);

  @Select("""
    select stat_date, coalesce(sum(pv), 0) as cnt
    from analytics_daily_pages
    where stat_date between #{from} and #{to}
    group by stat_date
    order by stat_date asc
    """)
  List<DateCountRow> dailyPvBetween(@Param("from") LocalDate from, @Param("to") LocalDate to);

  @Select("""
    select stat_date, count(*) as cnt
    from analytics_daily_visitors
    where stat_date between #{from} and #{to}
    group by stat_date
    order by stat_date asc
    """)
  List<DateCountRow> dailyUvBetween(@Param("from") LocalDate from, @Param("to") LocalDate to);

  @Select("""
    select source_bucket, coalesce(sum(pv), 0) as cnt
    from analytics_daily_pages
    where stat_date between #{from} and #{to}
    group by source_bucket
    order by cnt desc, source_bucket asc
    """)
  List<SourceCountRow> sourcePvBetween(@Param("from") LocalDate from, @Param("to") LocalDate to);

  @Select("""
    select source_bucket, count(*) as cnt
    from analytics_daily_visitors
    where stat_date between #{from} and #{to}
    group by source_bucket
    order by cnt desc, source_bucket asc
    """)
  List<SourceCountRow> sourceUvBetween(@Param("from") LocalDate from, @Param("to") LocalDate to);

  @Select("""
    select
      product_slug,
      max(product_title) as product_title,
      coalesce(sum(views), 0) as views,
      coalesce(sum(inquiry_clicks), 0) as inquiry_clicks
    from analytics_daily_products
    where stat_date between #{from} and #{to}
    group by product_slug
    order by views desc, inquiry_clicks desc, product_slug asc
    limit #{limit}
    """)
  List<TopProductStat> topProductsBetween(
    @Param("from") LocalDate from,
    @Param("to") LocalDate to,
    @Param("limit") int limit
  );
}

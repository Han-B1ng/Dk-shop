package com.hanb1ng.shop.order;

import static com.hanb1ng.shop.order.OrderModels.*;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.hanb1ng.shop.product.Models.Delivery;
import com.hanb1ng.shop.product.Models.Pricing;
import java.math.BigDecimal;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

@Repository
class OrderStore {

  record Product(long id, String slug, String title, String status, Pricing pricing, Delivery delivery,
                 String source, String config) {}
  record Sku(long id, String name, BigDecimal price, int stock) {}
  record Locked(UUID no, Long skuId, BigDecimal amount, Delivery delivery, Status status,
                PaymentStatus payment, DeliveryStatus fulfillment, Instant expiresAt, String content) {}

  private static final String VIEW = """
    select o.*,
      coalesce((select jsonb_agg(jsonb_build_object('at', e.at, 'message', e.message) order by e.id)
                from order_events e where e.order_no=o.order_no), '[]'::jsonb) as events,
      coalesce((select jsonb_agg(jsonb_build_object('at', p.at, 'amount', p.amount, 'status', p.status) order by p.id)
                from order_payments p where p.order_no=o.order_no), '[]'::jsonb) as payments
    from shop_orders o
    """;
  private static final TypeReference<Map<String, String>> FIELDS = new TypeReference<>() {};
  private static final TypeReference<List<Event>> EVENTS = new TypeReference<>() {};
  private static final TypeReference<List<Payment>> PAYMENTS = new TypeReference<>() {};

  private final JdbcClient sql;
  private final ObjectMapper json;

  OrderStore(JdbcClient sql, ObjectMapper json) {
    this.sql = sql;
    this.json = json;
  }

  long lockUser(String username) {
    return sql.sql("select id from users where username=? for no key update")
      .param(username).query(Long.class).single();
  }

  Order byRequest(long userId, UUID requestId) {
    return sql.sql(VIEW + " where o.user_id=? and o.request_id=?")
      .params(userId, requestId).query(this::mapOrder).optional().orElse(null);
  }

  Product lockProduct(String slug) {
    return sql.sql("""
      select id,slug,title,status,pricing_type,delivery_type,source_type,extra_config::text
      from products where slug=? for no key update
      """).param(slug).query((r, n) -> new Product(
        r.getLong("id"), r.getString("slug"), r.getString("title"), r.getString("status"),
        Pricing.valueOf(r.getString("pricing_type")), Delivery.valueOf(r.getString("delivery_type")),
        r.getString("source_type"), r.getString("extra_config")
      )).optional().orElse(null);
  }

  Sku lockSku(long productId, String name) {
    return sql.sql("select id,name,price,stock from product_skus where product_id=? and name=? for no key update")
      .params(productId, name).query((r, n) -> new Sku(
        r.getLong("id"), r.getString("name"), r.getBigDecimal("price"), r.getInt("stock")
      )).optional().orElse(null);
  }

  long reservations(long skuId) {
    return sql.sql("select count(*) from shop_orders where reserved_sku_id=?")
      .param(skuId).query(Long.class).single();
  }

  void create(UUID no, long owner, UUID request, Product product, Sku sku, Create input, Instant now,
              Instant expiresAt) {
    sql.sql("""
      insert into shop_orders(order_no,user_id,request_id,reserved_sku_id,slug,title,sku_name,amount,contact,
        fields,delivery_type,status,payment_status,delivery_status,created_at,expires_at)
      values(?,?,?,?,?,?,?,?,?,cast(? as jsonb),?,'PENDING_PAYMENT','UNPAID','PENDING',?,?)
      """).params(no, owner, request, sku.id(), product.slug(), product.title(), sku.name(), sku.price(),
        input.contact(), write(input.fields()), product.delivery().name(), timestamp(now), timestamp(expiresAt)).update();
  }

  Order view(UUID no) {
    return sql.sql(VIEW + " where o.order_no=?").param(no).query(this::mapOrder).single();
  }

  Order ownedView(UUID no, String username) {
    return sql.sql(VIEW + " where o.order_no=? and o.user_id=(select id from users where username=?)")
      .params(no, username).query(this::mapOrder).optional().orElse(null);
  }

  List<Order> list(String username) {
    String sort = " order by o.created_at desc, o.order_no";
    if (username == null) return sql.sql(VIEW + sort).query(this::mapOrder).list();
    return sql.sql(VIEW + " where o.user_id=(select id from users where username=?)" + sort)
      .param(username).query(this::mapOrder).list();
  }

  Locked lock(UUID no, String username) {
    String query = "select * from shop_orders where order_no=?";
    if (username == null) {
      return sql.sql(query + " for no key update").param(no).query(this::locked).optional().orElse(null);
    }
    return sql.sql(query + " and user_id=(select id from users where username=?) for no key update")
      .params(no, username).query(this::locked).optional().orElse(null);
  }

  List<Locked> expired() {
    return sql.sql("""
      select * from shop_orders where status='PENDING_PAYMENT' and expires_at <= now()
      order by expires_at limit 100 for no key update skip locked
      """).query(this::locked).list();
  }

  List<Locked> supplierChecks() {
    return sql.sql("""
      select * from shop_orders
      where check_after <= now()
        and not exists (select 1 from procurement_orders p where p.order_no = shop_orders.order_no)
      order by check_after limit 100 for no key update skip locked
      """).query(this::locked).list();
  }

  void event(UUID no, String message) {
    sql.sql("insert into order_events(order_no,message) values (?,?)").params(no, message).update();
  }

  boolean payment(UUID no, BigDecimal amount, PaymentResult result) {
    return sql.sql("insert into order_payments(order_no,amount,status) values (?,?,?) on conflict do nothing")
      .params(no, amount, result.name()).update() == 1;
  }

  void transition(UUID no, Status status, PaymentStatus payment, DeliveryStatus delivery,
                  String content, Instant checkAfter) {
    sql.sql("""
      update shop_orders set status=?,payment_status=?,delivery_status=?,content=?,check_after=?,
        reserved_sku_id=null where order_no=?
      """).param(status.name()).param(payment.name()).param(delivery.name())
      .param(content).param(checkAfter == null ? null : timestamp(checkAfter)).param(no).update();
  }

  void consumeStock(long skuId) {
    if (sql.sql("update product_skus set stock=stock-1 where id=? and stock>0").param(skuId).update() != 1) {
      throw new IllegalStateException("订单预留库存缺失");
    }
  }

  boolean reserveCode(UUID no, long skuId) {
    return sql.sql("""
      update test_license_codes set order_no=?
      where id=(select id from test_license_codes where sku_id=? and order_no is null
                order by id limit 1 for update skip locked)
      """).params(no, skuId).update() == 1;
  }

  void releaseCode(UUID no) {
    sql.sql("update test_license_codes set order_no=null where order_no=? and used_at is null").param(no).update();
  }

  String consumeCode(UUID no) {
    return sql.sql("""
      update test_license_codes set used_at=clock_timestamp()
      where order_no=? and used_at is null returning code
      """).param(no).query(String.class).single();
  }

  List<Inventory> inventory() {
    return sql.sql("""
      select p.slug,s.name as sku_name,
        count(c.id) filter (where c.order_no is null) as available,
        count(c.id) filter (where c.used_at is not null) as used
      from products p join product_skus s on s.product_id=p.id
      left join test_license_codes c on c.sku_id=s.id
      where p.delivery_type='LICENSE_KEY'
      group by p.slug,s.name order by p.slug,s.name
      """).query(Inventory.class).list();
  }

  boolean addCode(long skuId, String code) {
    return sql.sql("insert into test_license_codes(sku_id,code) values (?,?) on conflict (code) do nothing")
      .params(skuId, code).update() == 1;
  }

  private Locked locked(ResultSet r, int index) throws SQLException {
    return new Locked(r.getObject("order_no", UUID.class), r.getObject("reserved_sku_id", Long.class),
      r.getBigDecimal("amount"), Delivery.valueOf(r.getString("delivery_type")),
      Status.valueOf(r.getString("status")), PaymentStatus.valueOf(r.getString("payment_status")),
      DeliveryStatus.valueOf(r.getString("delivery_status")), instant(r, "expires_at"), r.getString("content"));
  }

  private Order mapOrder(ResultSet r, int index) throws SQLException {
    return new Order(r.getString("order_no"), r.getString("slug"), r.getString("title"), r.getString("sku_name"),
      r.getBigDecimal("amount"), r.getString("contact"), read(r.getString("fields"), FIELDS),
      Delivery.valueOf(r.getString("delivery_type")), Status.valueOf(r.getString("status")),
      PaymentStatus.valueOf(r.getString("payment_status")), DeliveryStatus.valueOf(r.getString("delivery_status")),
      instant(r, "created_at"), instant(r, "expires_at"), r.getString("content"),
      read(r.getString("events"), EVENTS), read(r.getString("payments"), PAYMENTS));
  }

  private static Instant instant(ResultSet r, String column) throws SQLException {
    return r.getObject(column, OffsetDateTime.class).toInstant();
  }

  private static OffsetDateTime timestamp(Instant instant) {
    return instant.atOffset(ZoneOffset.UTC);
  }

  private <T> T read(String value, TypeReference<T> type) {
    try {
      return json.readValue(value, type);
    } catch (JsonProcessingException e) {
      throw new IllegalStateException("无法读取模拟订单数据", e);
    }
  }

  private String write(Map<String, String> value) {
    try {
      return json.writeValueAsString(value);
    } catch (JsonProcessingException e) {
      throw new IllegalArgumentException("无法写入订单字段", e);
    }
  }
}

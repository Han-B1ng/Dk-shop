package com.hanb1ng.shop.procurement;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.hanb1ng.shop.order.OrderModels.DeliveryStatus;
import com.hanb1ng.shop.order.OrderModels.PaymentStatus;
import com.hanb1ng.shop.order.OrderModels.Status;
import com.hanb1ng.shop.procurement.ProcurementModels.ProcurementOrderView;
import com.hanb1ng.shop.procurement.ProcurementModels.ProcurementStatus;
import com.hanb1ng.shop.procurement.ProcurementModels.SupplierProductPolicyView;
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
class ProcurementStore {

  record PaidOrderContext(
    UUID orderNo,
    String slug,
    BigDecimal amount,
    String contact,
    Map<String, String> fields
  ) {}

  record SupplierTarget(
    long productId,
    String supplierCode,
    String externalId,
    boolean remoteActive,
    boolean autoProcureEnabled,
    BigDecimal minProfitAmount
  ) {}

  record ProcurementRow(
    long id,
    String requestNo,
    UUID orderNo,
    String supplierCode,
    String externalProductId,
    int quantity,
    BigDecimal saleAmount,
    BigDecimal quotedCost,
    BigDecimal minProfitRequired,
    ProcurementStatus status,
    String supplierOrderNo,
    String failureReason,
    String deliveryPayload,
    Instant nextQueryAt,
    int queryAttempts,
    Instant createdAt,
    Instant updatedAt
  ) {}

  private static final TypeReference<Map<String, String>> FIELDS_TYPE = new TypeReference<>() {};

  private final JdbcClient sql;
  private final ObjectMapper json;

  ProcurementStore(JdbcClient sql, ObjectMapper json) {
    this.sql = sql;
    this.json = json;
  }

  PaidOrderContext findPaidOrder(UUID orderNo) {
    return sql
      .sql("""
        select order_no,slug,amount,contact,fields::text as fields_text
        from shop_orders
        where order_no=? and payment_status='PAID'
        """)
      .param(orderNo)
      .query((r, n) -> new PaidOrderContext(
        r.getObject("order_no", UUID.class),
        r.getString("slug"),
        r.getBigDecimal("amount"),
        r.getString("contact"),
        readFields(r.getString("fields_text"))
      ))
      .optional()
      .orElse(null);
  }

  SupplierTarget findSupplierTargetBySlug(String slug) {
    return sql
      .sql("""
        select sp.product_id,sp.supplier_code,sp.external_id,sp.remote_active,
               sp.auto_procure_enabled,sp.min_profit_amount
        from supplier_products sp
        join products p on p.id = sp.product_id
        where p.slug = ?
        limit 1
        """)
      .param(slug)
      .query((r, n) -> new SupplierTarget(
        r.getLong("product_id"),
        r.getString("supplier_code"),
        r.getString("external_id"),
        r.getBoolean("remote_active"),
        r.getBoolean("auto_procure_enabled"),
        r.getBigDecimal("min_profit_amount")
      ))
      .optional()
      .orElse(null);
  }

  ProcurementRow findByOrderNo(UUID orderNo) {
    return sql
      .sql("select * from procurement_orders where order_no=?")
      .param(orderNo)
      .query(this::mapRow)
      .optional()
      .orElse(null);
  }

  ProcurementRow lockByRequestNo(String requestNo) {
    return sql
      .sql("select * from procurement_orders where request_no=? for no key update")
      .param(requestNo)
      .query(this::mapRow)
      .optional()
      .orElse(null);
  }

  List<ProcurementRow> lockDueTimeouts(int limit) {
    return sql
      .sql("""
        select * from procurement_orders
        where status='UNKNOWN_TIMEOUT' and next_query_at is not null and next_query_at <= now()
        order by next_query_at
        limit ?
        for no key update skip locked
        """)
      .param(limit)
      .query(this::mapRow)
      .list();
  }

  void insertPending(
    String requestNo,
    UUID orderNo,
    String supplierCode,
    String externalProductId,
    int quantity,
    BigDecimal saleAmount
  ) {
    sql
      .sql("""
        insert into procurement_orders(
          request_no,order_no,supplier_code,external_product_id,quantity,sale_amount,status
        ) values(?,?,?,?,?,?,'PENDING')
        """)
      .params(requestNo, orderNo, supplierCode, externalProductId, quantity, saleAmount)
      .update();
  }

  void markQuoted(String requestNo, BigDecimal quotedCost, BigDecimal minProfitRequired) {
    sql
      .sql("""
        update procurement_orders
        set status='QUOTED',quoted_cost=?,min_profit_required=?,updated_at=clock_timestamp()
        where request_no=?
        """)
      .params(quotedCost, minProfitRequired, requestNo)
      .update();
  }

  void markCircuitBroken(String requestNo, BigDecimal quotedCost, BigDecimal minProfitRequired, String reason) {
    sql
      .sql("""
        update procurement_orders
        set status='CIRCUIT_BROKEN',quoted_cost=?,min_profit_required=?,failure_reason=?,
            next_query_at=null,updated_at=clock_timestamp()
        where request_no=?
        """)
      .params(quotedCost, minProfitRequired, reason, requestNo)
      .update();
  }

  void markManualFallback(String requestNo, String reason) {
    sql
      .sql("""
        update procurement_orders
        set status='MANUAL_FALLBACK',failure_reason=?,next_query_at=null,updated_at=clock_timestamp()
        where request_no=?
        """)
      .params(reason, requestNo)
      .update();
  }

  void markSubmitted(String requestNo) {
    sql
      .sql("""
        update procurement_orders
        set status='SUBMITTED',updated_at=clock_timestamp()
        where request_no=?
        """)
      .param(requestNo)
      .update();
  }

  void markDelivered(String requestNo, String supplierOrderNo, String deliveryPayload) {
    sql
      .sql("""
        update procurement_orders
        set status='DELIVERED',supplier_order_no=coalesce(?,supplier_order_no),
            delivery_payload=?,failure_reason=null,next_query_at=null,updated_at=clock_timestamp()
        where request_no=?
        """)
      .params(supplierOrderNo, deliveryPayload, requestNo)
      .update();
  }

  void markTimeout(String requestNo, String reason, Instant nextQueryAt, int queryAttempts) {
    sql
      .sql("""
        update procurement_orders
        set status='UNKNOWN_TIMEOUT',failure_reason=?,next_query_at=?,query_attempts=?,updated_at=clock_timestamp()
        where request_no=?
        """)
      .params(reason, ts(nextQueryAt), queryAttempts, requestNo)
      .update();
  }

  void markFailed(String requestNo, String supplierOrderNo, String reason) {
    sql
      .sql("""
        update procurement_orders
        set status='FAILED',supplier_order_no=coalesce(?,supplier_order_no),
            failure_reason=?,next_query_at=null,updated_at=clock_timestamp()
        where request_no=?
        """)
      .params(supplierOrderNo, reason, requestNo)
      .update();
  }

  void completeShopOrder(UUID orderNo, String deliveryContent, String eventMessage) {
    sql
      .sql("""
        update shop_orders
        set status=?,payment_status=?,delivery_status=?,content=?,check_after=null,reserved_sku_id=null
        where order_no=?
        """)
      .params(Status.COMPLETED.name(), PaymentStatus.PAID.name(), DeliveryStatus.DELIVERED.name(), deliveryContent, orderNo)
      .update();
    addOrderEvent(orderNo, eventMessage);
  }

  void markShopOrderManualReview(UUID orderNo, String eventMessage) {
    sql
      .sql("""
        update shop_orders
        set status=?,payment_status=?,delivery_status=?,check_after=null,reserved_sku_id=null
        where order_no=?
        """)
      .params(Status.PROCESSING.name(), PaymentStatus.PAID.name(), DeliveryStatus.MANUAL_REVIEW.name(), orderNo)
      .update();
    addOrderEvent(orderNo, eventMessage);
  }

  void markShopOrderUnknown(UUID orderNo, Instant checkAfter, String eventMessage) {
    sql
      .sql("""
        update shop_orders
        set status=?,payment_status=?,delivery_status=?,check_after=?,reserved_sku_id=null
        where order_no=?
        """)
      .params(Status.PROCESSING.name(), PaymentStatus.PAID.name(), DeliveryStatus.UNKNOWN.name(), ts(checkAfter), orderNo)
      .update();
    addOrderEvent(orderNo, eventMessage);
  }

  String consumeReservedLicenseCode(UUID orderNo) {
    return sql
      .sql("""
        update test_license_codes set used_at=clock_timestamp()
        where order_no=? and used_at is null returning code
        """)
      .param(orderNo)
      .query(String.class)
      .optional()
      .orElse(null);
  }

  void addOrderEvent(UUID orderNo, String message) {
    sql.sql("insert into order_events(order_no,message) values (?,?)").params(orderNo, message).update();
  }

  long countWhitelistedProducts() {
    return sql
      .sql("select count(*) from supplier_products where auto_procure_enabled = true")
      .query(Long.class)
      .single();
  }

  List<SupplierProductPolicyView> listProductPolicies() {
    return sql
      .sql("""
        select sp.product_id,p.slug as product_slug,sp.raw_name,sp.external_id,
               sp.remote_active,sp.auto_procure_enabled,sp.min_profit_amount
        from supplier_products sp
        join products p on p.id = sp.product_id
        order by sp.id
        """)
      .query((r, n) -> new SupplierProductPolicyView(
        r.getLong("product_id"),
        r.getString("product_slug"),
        r.getString("raw_name"),
        r.getString("external_id"),
        r.getBoolean("remote_active"),
        r.getBoolean("auto_procure_enabled"),
        r.getBigDecimal("min_profit_amount")
      ))
      .list();
  }

  boolean updateProductPolicy(long productId, boolean autoProcureEnabled, BigDecimal minProfitAmount) {
    return sql
      .sql("""
        update supplier_products
        set auto_procure_enabled=?,min_profit_amount=?
        where product_id=?
        """)
      .params(autoProcureEnabled, minProfitAmount, productId)
      .update() == 1;
  }

  List<ProcurementOrderView> listProcurementOrders(int limit) {
    return sql
      .sql("select * from procurement_orders order by id desc limit ?")
      .param(limit)
      .query((r, n) -> toView(mapRow(r, n)))
      .list();
  }

  static ProcurementOrderView toView(ProcurementRow row) {
    return new ProcurementOrderView(
      row.requestNo(),
      row.orderNo().toString(),
      row.supplierCode(),
      row.externalProductId(),
      row.quantity(),
      row.saleAmount(),
      row.quotedCost(),
      row.minProfitRequired(),
      row.status(),
      row.supplierOrderNo(),
      row.failureReason(),
      row.queryAttempts(),
      row.nextQueryAt(),
      row.createdAt(),
      row.updatedAt()
    );
  }

  private ProcurementRow mapRow(ResultSet r, int index) throws SQLException {
    OffsetDateTime nextQueryAt = r.getObject("next_query_at", OffsetDateTime.class);
    return new ProcurementRow(
      r.getLong("id"),
      r.getString("request_no"),
      r.getObject("order_no", UUID.class),
      r.getString("supplier_code"),
      r.getString("external_product_id"),
      r.getInt("quantity"),
      r.getBigDecimal("sale_amount"),
      r.getBigDecimal("quoted_cost"),
      r.getBigDecimal("min_profit_required"),
      ProcurementStatus.valueOf(r.getString("status")),
      r.getString("supplier_order_no"),
      r.getString("failure_reason"),
      r.getString("delivery_payload"),
      nextQueryAt == null ? null : nextQueryAt.toInstant(),
      r.getInt("query_attempts"),
      r.getObject("created_at", OffsetDateTime.class).toInstant(),
      r.getObject("updated_at", OffsetDateTime.class).toInstant()
    );
  }

  private Map<String, String> readFields(String raw) {
    if (raw == null || raw.isBlank()) return Map.of();
    try {
      return json.readValue(raw, FIELDS_TYPE);
    } catch (JsonProcessingException e) {
      return Map.of();
    }
  }

  private static OffsetDateTime ts(Instant instant) {
    return instant == null ? null : instant.atOffset(ZoneOffset.UTC);
  }
}

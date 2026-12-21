package com.hanb1ng.shop.payment;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.hanb1ng.shop.order.OrderModels.DeliveryStatus;
import com.hanb1ng.shop.order.OrderModels.PaymentResult;
import com.hanb1ng.shop.order.OrderModels.PaymentStatus;
import com.hanb1ng.shop.order.OrderModels.Status;
import com.hanb1ng.shop.payment.PaymentModels.PaymentChannel;
import com.hanb1ng.shop.payment.PaymentModels.PaymentTransactionView;
import com.hanb1ng.shop.payment.PaymentModels.PaymentTxStatus;
import com.hanb1ng.shop.product.Models.Delivery;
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
class PaymentStore {

  record OrderSnapshot(
    UUID orderNo,
    Long reservedSkuId,
    String title,
    String skuName,
    BigDecimal amount,
    Delivery deliveryType,
    Status status,
    PaymentStatus paymentStatus,
    Instant expiresAt
  ) {}

  record TxRow(
    long id,
    String paymentNo,
    UUID orderNo,
    PaymentChannel channel,
    PaymentTxStatus status,
    BigDecimal amount,
    String providerTradeNo,
    String payUrl,
    String confirmedBy,
    Instant paidAt,
    Instant createdAt
  ) {}

  private final JdbcClient sql;
  private final ObjectMapper json;

  PaymentStore(JdbcClient sql, ObjectMapper json) {
    this.sql = sql;
    this.json = json;
  }

  OrderSnapshot lockOwnedOrder(UUID orderNo, String username) {
    return sql
      .sql("""
        select order_no,reserved_sku_id,title,sku_name,amount,delivery_type,status,payment_status,expires_at
        from shop_orders
        where order_no=? and user_id=(select id from users where username=?)
        for no key update
        """)
      .params(orderNo, username)
      .query(this::mapOrder)
      .optional()
      .orElse(null);
  }

  OrderSnapshot lockOrder(UUID orderNo) {
    return sql
      .sql("""
        select order_no,reserved_sku_id,title,sku_name,amount,delivery_type,status,payment_status,expires_at
        from shop_orders
        where order_no=?
        for no key update
        """)
      .param(orderNo)
      .query(this::mapOrder)
      .optional()
      .orElse(null);
  }

  TxRow findPendingTx(UUID orderNo, PaymentChannel channel) {
    return sql
      .sql("""
        select id,payment_no,order_no,channel,status,amount,provider_trade_no,pay_url,confirmed_by,paid_at,created_at
        from payment_transactions
        where order_no=? and channel=? and status='PENDING'
        order by id desc limit 1
        """)
      .params(orderNo, channel.name())
      .query(this::mapTx)
      .optional()
      .orElse(null);
  }

  TxRow lockTxByPaymentNo(String paymentNo) {
    return sql
      .sql("""
        select id,payment_no,order_no,channel,status,amount,provider_trade_no,pay_url,confirmed_by,paid_at,created_at
        from payment_transactions
        where payment_no=?
        for no key update
        """)
      .param(paymentNo)
      .query(this::mapTx)
      .optional()
      .orElse(null);
  }

  void insertTx(String paymentNo, UUID orderNo, PaymentChannel channel, BigDecimal amount, String payUrl) {
    sql
      .sql("""
        insert into payment_transactions(payment_no,order_no,channel,status,amount,pay_url)
        values(?,?,?,'PENDING',?,?)
        """)
      .params(paymentNo, orderNo, channel.name(), amount, payUrl)
      .update();
  }

  void markTxPaid(
    String paymentNo,
    String providerTradeNo,
    Map<String, Object> rawNotify,
    String confirmedBy,
    Instant paidAt
  ) {
    sql
      .sql("""
        update payment_transactions
        set status='PAID',provider_trade_no=?,raw_notify=cast(? as jsonb),confirmed_by=?,paid_at=?,updated_at=clock_timestamp()
        where payment_no=?
        """)
      .params(providerTradeNo, toJson(rawNotify), confirmedBy, ts(paidAt), paymentNo)
      .update();
  }

  void closeOtherPendingTxs(UUID orderNo, String excludePaymentNo) {
    sql
      .sql("""
        update payment_transactions
        set status='CLOSED',updated_at=clock_timestamp()
        where order_no=? and payment_no<>? and status='PENDING'
        """)
      .params(orderNo, excludePaymentNo)
      .update();
  }

  boolean recordOrderPayment(UUID orderNo, BigDecimal amount, PaymentResult result) {
    return sql
      .sql("insert into order_payments(order_no,amount,status) values (?,?,?) on conflict do nothing")
      .params(orderNo, amount, result.name())
      .update() == 1;
  }

  void consumeReservedStock(long skuId) {
    if (sql.sql("update product_skus set stock=stock-1 where id=? and stock>0").param(skuId).update() != 1) {
      throw new IllegalStateException("订单预留库存缺失");
    }
  }

  void markOrderPaid(UUID orderNo, PaymentChannel channel, String paymentRef, Instant paidAt) {
    sql
      .sql("""
        update shop_orders
        set status=?,payment_status=?,delivery_status=?,payment_channel=?,payment_ref=?,paid_at=?,reserved_sku_id=null
        where order_no=?
        """)
      .params(
        Status.PROCESSING.name(),
        PaymentStatus.PAID.name(),
        DeliveryStatus.PROCESSING.name(),
        channel.name(),
        paymentRef,
        ts(paidAt),
        orderNo
      )
      .update();
  }

  void addOrderEvent(UUID orderNo, String message) {
    sql.sql("insert into order_events(order_no,message) values (?,?)").params(orderNo, message).update();
  }

  void logApi(String operation, Integer statusCode, Map<String, Object> details) {
    sql
      .sql("insert into api_logs(operation,status_code,details) values(?,?,cast(? as jsonb))")
      .params(operation, statusCode, toJson(details))
      .update();
  }

  List<PaymentTransactionView> listRecent(int limit) {
    return sql
      .sql("""
        select id,payment_no,order_no,channel,status,amount,provider_trade_no,pay_url,confirmed_by,paid_at,created_at
        from payment_transactions
        order by id desc
        limit ?
        """)
      .param(limit)
      .query((r, n) -> {
        TxRow tx = mapTx(r, n);
        return new PaymentTransactionView(
          tx.paymentNo(),
          tx.orderNo().toString(),
          tx.channel(),
          tx.status(),
          tx.amount(),
          tx.providerTradeNo(),
          tx.confirmedBy(),
          tx.paidAt(),
          tx.createdAt()
        );
      })
      .list();
  }

  private OrderSnapshot mapOrder(ResultSet r, int index) throws SQLException {
    return new OrderSnapshot(
      r.getObject("order_no", UUID.class),
      r.getObject("reserved_sku_id", Long.class),
      r.getString("title"),
      r.getString("sku_name"),
      r.getBigDecimal("amount"),
      Delivery.valueOf(r.getString("delivery_type")),
      Status.valueOf(r.getString("status")),
      PaymentStatus.valueOf(r.getString("payment_status")),
      instant(r, "expires_at")
    );
  }

  private TxRow mapTx(ResultSet r, int index) throws SQLException {
    OffsetDateTime paidAt = r.getObject("paid_at", OffsetDateTime.class);
    return new TxRow(
      r.getLong("id"),
      r.getString("payment_no"),
      r.getObject("order_no", UUID.class),
      PaymentChannel.valueOf(r.getString("channel")),
      PaymentTxStatus.valueOf(r.getString("status")),
      r.getBigDecimal("amount"),
      r.getString("provider_trade_no"),
      r.getString("pay_url"),
      r.getString("confirmed_by"),
      paidAt == null ? null : paidAt.toInstant(),
      instant(r, "created_at")
    );
  }

  private static Instant instant(ResultSet r, String col) throws SQLException {
    return r.getObject(col, OffsetDateTime.class).toInstant();
  }

  private static OffsetDateTime ts(Instant instant) {
    return instant.atOffset(ZoneOffset.UTC);
  }

  private String toJson(Map<String, Object> data) {
    if (data == null) return null;
    try {
      return json.writeValueAsString(data);
    } catch (JsonProcessingException e) {
      return "{}";
    }
  }
}

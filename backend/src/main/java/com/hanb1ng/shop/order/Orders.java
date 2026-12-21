package com.hanb1ng.shop.order;

import static com.hanb1ng.shop.order.OrderModels.*;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.hanb1ng.shop.product.CatalogCache;
import com.hanb1ng.shop.product.Models.Delivery;
import com.hanb1ng.shop.product.Models.FormField;
import com.hanb1ng.shop.product.Models.Pricing;
import com.hanb1ng.shop.supplier.SupplierAdapter;
import java.time.Duration;
import java.time.Instant;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Conditional;
import org.springframework.core.env.Environment;
import org.springframework.core.env.Profiles;
import org.springframework.http.HttpStatus;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

@Service
@Conditional(OrdersEnabledCondition.class)
class Orders {

  private static final Duration RESERVATION = Duration.ofMinutes(15);
  private static final Duration SUPPLIER_LOOKUP_DELAY = Duration.ofSeconds(10);
  private static final TypeReference<List<FormField>> FORM_FIELDS = new TypeReference<>() {};

  private final OrderStore db;
  private final ObjectMapper json;
  private final SupplierAdapter supplier;
  private final CatalogCache cache;
  private final boolean simulatedOrdersEnabled;

  Orders(
    OrderStore db,
    ObjectMapper json,
    SupplierAdapter supplier,
    CatalogCache cache,
    @Value("${shop.orders.enabled:false}") boolean simulatedOrders,
    Environment environment
  ) {
    this.db = db;
    this.json = json;
    this.supplier = supplier;
    this.cache = cache;
    this.simulatedOrdersEnabled = simulatedOrders && !environment.acceptsProfiles(Profiles.of("prod"));
  }

  @Transactional
  public Order create(String username, Create input) {
    UUID requestId = UUID.fromString(input.requestId());
    long owner = db.lockUser(username);
    var prior = db.byRequest(owner, requestId);
    if (prior != null) {
      if (!prior.slug().equals(input.slug()) || !prior.skuName().equals(input.skuName())
          || prior.amount().compareTo(input.expectedPrice()) != 0 || !prior.contact().equals(input.contact())
          || !prior.fields().equals(input.fields())) {
        throw conflict("该下单请求编号已用于其他内容");
      }
      return prior;
    }

    var product = db.lockProduct(input.slug());
    if (product == null || !product.status().equals("PUBLISHED")) throw missing("商品未上架");
    if (product.pricing() == Pricing.CUSTOM || product.delivery() == Delivery.CONTACT) {
      throw conflict("请私信确认需求与报价");
    }
    if (product.source().equals("SUPPLIER") && !supplier.available(product.id())) {
      throw conflict("供应商侧暂时缺货或维护中");
    }
    if (product.pricing() == Pricing.COST_PLUS && !product.source().equals("SUPPLIER")) {
      throw conflict("暂未开放购买");
    }

    var sku = db.lockSku(product.id(), input.skuName());
    if (sku == null) throw missing("规格不存在");
    if (sku.price().compareTo(input.expectedPrice()) != 0) throw conflict("规格价格已变化，请刷新后重试");
    validateFields(product.config(), input.fields());
    if (sku.stock() <= db.reservations(sku.id())) throw conflict("库存不足");

    Instant now = Instant.now();
    UUID no = UUID.randomUUID();
    db.create(no, owner, requestId, product, sku, input, now, now.plus(RESERVATION));
    if (product.delivery() == Delivery.LICENSE_KEY && !db.reserveCode(no, sku.id())) {
      throw conflict("测试卡密库存不足");
    }
    db.event(no, "模拟订单已创建，库存已预留 15 分钟");
    cache.evictAll();
    return db.view(no);
  }

  Order own(String username, UUID no) {
    var order = db.ownedView(no, username);
    if (order == null) throw missing("订单不存在");
    return order;
  }

  List<Order> list(String username) {
    return db.list(username);
  }

  @Transactional
  public Order cancel(String username, UUID no) {
    var order = lock(no, username);
    if (expireIfDue(order) || order.status() == Status.CLOSED || order.status() == Status.CANCELLED) {
      return db.view(no);
    }
    if (order.status() != Status.PENDING_PAYMENT) throw conflict("当前订单状态不可取消");
    release(order, Status.CANCELLED, "订单已取消，库存已释放");
    return db.view(no);
  }

  @Transactional
  public Order pay(String username, UUID no, Pay input) {
    if (!simulatedOrdersEnabled) {
      throw missing("模拟支付已关闭，请使用在线支付接口");
    }
    var order = lock(no, username);
    if (expireIfDue(order) || order.status() == Status.CLOSED) return db.view(no);
    if (order.amount().compareTo(input.amount()) != 0) throw conflict("模拟支付金额与订单金额不符");
    if (order.payment() == PaymentStatus.PAID) return db.view(no);
    if (order.status() != Status.PENDING_PAYMENT) throw conflict("当前订单状态不可支付");
    if (input.scenario() == Scenario.TIMEOUT && order.delivery() != Delivery.API) {
      throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "仅 API 交付支持模拟供应商超时");
    }
    if (input.scenario() == Scenario.FAIL) {
      if (db.payment(no, order.amount(), PaymentResult.FAIL)) db.event(no, "模拟支付失败，可重新支付");
      return db.view(no);
    }
    db.payment(no, order.amount(), PaymentResult.SUCCESS);
    db.consumeStock(order.skuId());
    cache.evictAll();
    db.event(no, "模拟支付成功");
    deliver(order, input.scenario());
    return db.view(no);
  }

  private void deliver(OrderStore.Locked order, Scenario scenario) {
    UUID no = order.no();
    switch (order.delivery()) {
      case API -> {
        if (scenario == Scenario.TIMEOUT) {
          db.transition(no, Status.PROCESSING, PaymentStatus.PAID, DeliveryStatus.UNKNOWN, null,
            Instant.now().plus(SUPPLIER_LOOKUP_DELAY));
          db.event(no, "模拟供应商响应超时，等待查单");
        } else {
          delivered(no, "测试供应商交付 " + no, "模拟供应商已交付");
        }
      }
      case DOWNLOAD -> delivered(no, "测试文件已就绪", "测试下载已开放");
      case LICENSE_KEY -> delivered(no, db.consumeCode(no), "测试卡密已交付");
      case MANUAL -> {
        db.transition(no, Status.PROCESSING, PaymentStatus.PAID, DeliveryStatus.PROCESSING, null, null);
        db.event(no, "等待管理员处理测试交付");
      }
      case CONTACT -> throw new IllegalStateException("联系类商品不能通过订单交付");
    }
  }

  @Transactional
  public Order complete(UUID no, Complete input) {
    var order = lock(no, null);
    if (order.status() == Status.COMPLETED && input.content().equals(order.content())
        && (order.delivery() == Delivery.MANUAL || order.delivery() == Delivery.API)) return db.view(no);
    boolean manual = order.delivery() == Delivery.MANUAL && order.fulfillment() == DeliveryStatus.PROCESSING;
    boolean review = order.fulfillment() == DeliveryStatus.MANUAL_REVIEW;
    if (order.payment() != PaymentStatus.PAID || order.status() != Status.PROCESSING || !(manual || review)) {
      throw conflict("仅可完成人工交付或已转人工的模拟订单");
    }
    delivered(no, input.content(), "管理员已完成测试交付");
    return db.view(no);
  }

  String download(String username, UUID no) {
    var order = own(username, no);
    if (order.deliveryType() != Delivery.DOWNLOAD || order.status() != Status.COMPLETED
        || order.paymentStatus() != PaymentStatus.PAID || order.deliveryStatus() != DeliveryStatus.DELIVERED) {
      throw missing("测试下载不可用");
    }
    return "Biuix Shop 测试下载\n订单编号 " + no + "\n";
  }

  List<Inventory> inventory() {
    return db.inventory();
  }

  @Transactional
  public void addCodes(AddCodes input) {
    var product = db.lockProduct(input.slug());
    if (product == null || product.delivery() != Delivery.LICENSE_KEY) throw missing("卡密商品不存在");
    var sku = db.lockSku(product.id(), input.skuName());
    if (sku == null) throw missing("规格不存在");
    var codes = input.codes().stream().map(String::strip).sorted().toList();
    for (String code : codes) {
      if (!db.addCode(sku.id(), code)) throw conflict("测试卡密重复");
    }
  }

  @Scheduled(fixedDelay = 1000)
  @Transactional
  public void expireOrders() {
    for (var order : db.expired()) release(order, Status.CLOSED, "订单支付超时，库存已释放");
  }

  @Scheduled(fixedDelay = 1000)
  @Transactional
  public void checkSupplierOrders() {
    if (!simulatedOrdersEnabled) return;
    for (var order : db.supplierChecks()) {
      db.event(order.no(), "模拟供应商查单未确认交付结果");
      db.transition(order.no(), Status.PROCESSING, PaymentStatus.PAID, DeliveryStatus.MANUAL_REVIEW, null, null);
      db.event(order.no(), "订单已转人工处理");
    }
  }

  private void delivered(UUID no, String content, String event) {
    db.transition(no, Status.COMPLETED, PaymentStatus.PAID, DeliveryStatus.DELIVERED, content, null);
    db.event(no, event);
  }

  private OrderStore.Locked lock(UUID no, String owner) {
    var order = db.lock(no, owner);
    if (order == null) throw missing("订单不存在");
    return order;
  }

  private boolean expireIfDue(OrderStore.Locked order) {
    if (order.status() != Status.PENDING_PAYMENT || order.expiresAt().isAfter(Instant.now())) return false;
    release(order, Status.CLOSED, "订单支付超时，库存已释放");
    return true;
  }

  private void release(OrderStore.Locked order, Status status, String message) {
    if (order.delivery() == Delivery.LICENSE_KEY) db.releaseCode(order.no());
    db.transition(order.no(), status, PaymentStatus.UNPAID, DeliveryStatus.PENDING, null, null);
    db.event(order.no(), message);
    cache.evictAll();
  }

  private void validateFields(String config, Map<String, String> submitted) {
    Map<String, FormField> definitions = new HashMap<>();
    try {
      var fields = json.readTree(config).get("formFields");
      if (fields != null && !fields.isNull()) {
        for (var field : json.convertValue(fields, FORM_FIELDS)) {
          if (field == null || field.key() == null || field.type() == null
              || definitions.putIfAbsent(field.key(), field) != null) {
            throw new IllegalArgumentException("invalid form definition");
          }
        }
      }
    } catch (JsonProcessingException | IllegalArgumentException e) {
      throw conflict("商品表单配置无效");
    }
    if (!definitions.keySet().containsAll(submitted.keySet())) throw invalid("存在未定义的商品字段");
    for (var field : definitions.values()) {
      String value = submitted.get(field.key());
      if (value == null || value.isBlank()) {
        if (field.required()) throw invalid("请填写" + field.label());
        continue;
      }
      switch (field.type()) {
        case "select" -> {
          if (!field.options().contains(value)) throw invalid("请选择有效选项：" + field.label());
        }
        case "email" -> {
          if (!value.matches("[^\\s@]+@[^\\s@]+\\.[^\\s@]+")) throw invalid("请输入有效邮箱：" + field.label());
        }
        case "text", "textarea" -> {}
        default -> throw conflict("商品表单配置无效");
      }
    }
  }

  private static ResponseStatusException conflict(String message) {
    return new ResponseStatusException(HttpStatus.CONFLICT, message);
  }

  private static ResponseStatusException missing(String message) {
    return new ResponseStatusException(HttpStatus.NOT_FOUND, message);
  }

  private static ResponseStatusException invalid(String message) {
    return new ResponseStatusException(HttpStatus.BAD_REQUEST, message);
  }
}

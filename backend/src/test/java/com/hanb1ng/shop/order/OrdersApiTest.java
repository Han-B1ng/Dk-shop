package com.hanb1ng.shop.order;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.hasItem;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.hanb1ng.shop.supplier.HongyuClient.HongyuCommodity;
import com.hanb1ng.shop.supplier.SupplierSyncService;
import java.math.BigDecimal;
import java.time.Duration;
import java.time.Instant;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

@SpringBootTest(properties = {
  "spring.datasource.url=jdbc:postgresql://localhost:${SHOP_DB_PORT:15432}/shop_test",
  "shop.orders.enabled=true",
  "shop.supplier.sync-on-startup=false"
})
@AutoConfigureMockMvc
@Transactional
class OrdersApiTest {

  private static final String BASE = "/api/v1";
  private static final String ORDER = BASE + "/orders";
  private static final String ADMIN = BASE + "/admin";
  private static final String SKU = "测试规格";
  private static final BigDecimal PRICE = new BigDecimal("12.34");

  @Autowired MockMvc http;
  @Autowired ObjectMapper json;
  @Autowired JdbcTemplate sql;
  @Autowired BCryptPasswordEncoder encoder;
  @Autowired Orders orders;
  @Autowired SupplierSyncService supplier;

  @Test
  void reserveRetryCancelAndExpire() throws Exception {
    var buyer = login("m3_reserve", "USER");
    product("m3-download", "DOWNLOAD", 1);
    var input = checkout("m3-download", Map.of());
    var created = result(write(post(ORDER), buyer, input));
    String no = created.get("orderNo").asText();
    String path = ORDER + "/" + no;

    assertThat(created.get("status").asText()).isEqualTo("PENDING_PAYMENT");
    assertThat(Duration.between(Instant.parse(created.get("createdAt").asText()),
      Instant.parse(created.get("expiresAt").asText()))).isEqualTo(Duration.ofMinutes(15));
    write(post(ORDER), buyer, input).andExpect(jsonPath("$.orderNo").value(no));
    http.perform(get(BASE + "/products/m3-download")).andExpect(jsonPath("$.skus[0].stock").value(0));
    write(post(ORDER), buyer, checkout("m3-download", Map.of())).andExpect(status().isConflict());
    write(post(path + "/cancel"), buyer, null).andExpect(jsonPath("$.status").value("CANCELLED"));
    write(post(path + "/cancel"), buyer, null).andExpect(jsonPath("$.events.length()").value(2));
    http.perform(get(BASE + "/products/m3-download")).andExpect(jsonPath("$.skus[0].stock").value(1));

    var next = result(write(post(ORDER), buyer, checkout("m3-download", Map.of())));
    UUID nextNo = UUID.fromString(next.get("orderNo").asText());
    sql.update("update shop_orders set expires_at=now()-interval '1 second' where order_no=?", nextNo);
    orders.expireOrders();
    http.perform(get(ORDER + "/" + nextNo).session(buyer))
      .andExpect(jsonPath("$.status").value("CLOSED"))
      .andExpect(jsonPath("$.paymentStatus").value("UNPAID"));
    http.perform(get(BASE + "/products/m3-download")).andExpect(jsonPath("$.skus[0].stock").value(1));

    var late = result(write(post(ORDER), buyer, checkout("m3-download", Map.of())));
    UUID lateNo = UUID.fromString(late.get("orderNo").asText());
    sql.update("update shop_orders set expires_at=now()-interval '1 second' where order_no=?", lateNo);
    pay(buyer, ORDER + "/" + lateNo, PRICE, "SUCCESS")
      .andExpect(jsonPath("$.status").value("CLOSED"))
      .andExpect(jsonPath("$.payments").isEmpty());
  }

  @Test
  void snapshotsPaymentHistoryAndDownloadAreOwnerScoped() throws Exception {
    var buyer = login("m3_snapshot", "USER");
    var other = login("m3_other", "USER");
    var admin = login("m3_admin", "ADMIN");
    http.perform(get(ORDER)).andExpect(status().isUnauthorized());
    http.perform(get(ADMIN + "/orders").session(buyer)).andExpect(status().isForbidden());
    http.perform(post(ORDER).session(buyer)).andExpect(status().isForbidden());

    long id = product("m3-snapshot", "DOWNLOAD", 1);
    var no = result(write(post(ORDER), buyer, checkout("m3-snapshot", Map.of()))).get("orderNo").asText();
    String path = ORDER + "/" + no;
    http.perform(get(path + "/download").session(buyer)).andExpect(status().isNotFound());
    http.perform(get(path).session(other)).andExpect(status().isNotFound());
    write(post(path + "/cancel"), other, null).andExpect(status().isNotFound());
    pay(other, path, PRICE, "SUCCESS").andExpect(status().isNotFound());

    long skuBefore = skuId(id);
    var updated = productInput("m3-snapshot-new", "DOWNLOAD", 1, "改名", new BigDecimal("15.00"));
    write(put(ADMIN + "/products/" + id), admin, updated).andExpect(status().isOk());
    assertThat(skuId(id)).isEqualTo(skuBefore);
    http.perform(get(BASE + "/products/m3-snapshot-new")).andExpect(jsonPath("$.skus[0].stock").value(0));

    pay(buyer, path, new BigDecimal("15.00"), "SUCCESS").andExpect(status().isConflict());
    pay(buyer, path, PRICE, "FAIL")
      .andExpect(jsonPath("$.payments[0].status").value("FAIL"))
      .andExpect(jsonPath("$.paymentStatus").value("UNPAID"));
    pay(buyer, path, PRICE, "FAIL").andExpect(jsonPath("$.payments.length()").value(1));
    pay(buyer, path, PRICE, "SUCCESS")
      .andExpect(jsonPath("$.status").value("COMPLETED"))
      .andExpect(jsonPath("$.deliveryStatus").value("DELIVERED"))
      .andExpect(jsonPath("$.slug").value("m3-snapshot"))
      .andExpect(jsonPath("$.title").value("测试商品"))
      .andExpect(jsonPath("$.amount").value(12.34));
    pay(buyer, path, PRICE, "SUCCESS")
      .andExpect(jsonPath("$.payments.length()").value(2))
      .andExpect(jsonPath("$.payments[1].status").value("SUCCESS"));
    assertThat(sql.queryForObject("select stock from product_skus where id=?", Integer.class, skuBefore)).isZero();
    http.perform(get(path + "/download").session(other)).andExpect(status().isNotFound());
    http.perform(get(path + "/download").session(admin)).andExpect(status().isNotFound());
    http.perform(get(path + "/download").session(buyer)).andExpect(status().isOk())
      .andExpect(header().string("Content-Disposition", "attachment; filename=\"biuix-test-" + no + ".txt\""));
    http.perform(get(ORDER).session(other)).andExpect(jsonPath("$").isEmpty());
    http.perform(get(ORDER).session(buyer)).andExpect(jsonPath("$[0].orderNo").value(no));
    http.perform(get(ADMIN + "/orders").session(admin)).andExpect(jsonPath("$[*].orderNo", hasItem(no)));
  }

  @Test
  void rejectInvalidCheckoutAndProtectPendingSkuFromEdits() throws Exception {
    var buyer = login("m3_validate", "USER");
    var admin = login("m3_edit", "ADMIN");
    long productId = product("m3-forms", "MANUAL", 1);
    sql.update("""
      update products set extra_config='{"formFields":[
      {"key":"email","label":"测试邮箱","type":"email","required":true},
      {"key":"plan","label":"测试方案","type":"select","required":true,"options":["standard"]}
      ]}'::jsonb where id=?
      """, productId);
    var valid = Map.of("email", "buyer@example.test", "plan", "standard");
    write(post(ORDER), buyer, checkout("agent", Map.of())).andExpect(status().isConflict());
    write(post(ORDER), buyer, checkout("sample-template", Map.of())).andExpect(status().isNotFound());
    var badSku = checkout("m3-forms", valid);
    badSku.put("skuName", "不存在");
    write(post(ORDER), buyer, badSku).andExpect(status().isNotFound());
    var stale = checkout("m3-forms", valid);
    stale.put("expectedPrice", 1);
    write(post(ORDER), buyer, stale).andExpect(status().isConflict());
    var badId = checkout("m3-forms", valid);
    badId.put("requestId", "not-a-uuid");
    write(post(ORDER), buyer, badId).andExpect(status().isBadRequest());
    write(post(ORDER), buyer, checkout("m3-forms", Map.of())).andExpect(status().isBadRequest());
    write(post(ORDER), buyer, checkout("m3-forms", Map.of("email", "bad", "plan", "standard")))
      .andExpect(status().isBadRequest());
    write(post(ORDER), buyer, checkout("m3-forms", Map.of("email", "buyer@example.test", "plan", "other")))
      .andExpect(status().isBadRequest());
    write(post(ORDER), buyer, checkout("m3-forms", Map.of("email", "buyer@example.test", "extra", "1")))
      .andExpect(status().isBadRequest());
    write(post(ORDER), buyer, checkout("m3-forms", Map.of("email", 123, "plan", "standard")))
      .andExpect(status().isBadRequest());

    var created = checkout("m3-forms", valid);
    String no = result(write(post(ORDER), buyer, created)).get("orderNo").asText();
    created.put("contact", "another@example.test");
    write(post(ORDER), buyer, created).andExpect(status().isConflict());

    var edit = productInput("m3-forms", "MANUAL", 0, "编辑", PRICE);
    write(put(ADMIN + "/products/" + productId), admin, edit).andExpect(status().isConflict());
    edit.put("skus", List.of());
    write(put(ADMIN + "/products/" + productId), admin, edit).andExpect(status().isConflict());
    http.perform(get(ORDER + "/" + no).session(buyer))
      .andExpect(jsonPath("$.fields.email").value("buyer@example.test"));
  }

  @Test
  void supplierRefreshRespectsReservationAndTimeoutMovesToManualReview() throws Exception {
    var buyer = login("m3_supplier", "USER");
    var admin = login("m3_review", "ADMIN");
    var initial = commodity(PRICE);
    supplier.syncItems(List.of(initial));
    String slug = "hy-m3-it";
    var input = checkout(slug, Map.of());
    var sku = result(http.perform(get(BASE + "/products/" + slug))).get("skus").get(0);
    String name = sku.get("name").asText();
    BigDecimal displayPrice = sku.get("price").decimalValue();
    input.put("skuName", name);
    input.put("expectedPrice", displayPrice);
    String no = result(write(post(ORDER), buyer, input)).get("orderNo").asText();
    String path = ORDER + "/" + no;

    supplier.syncItems(List.of(commodity(new BigDecimal("13.00"))));
    http.perform(get(BASE + "/products/" + slug)).andExpect(jsonPath("$.skus[0].stock").value(0));
    supplier.syncItems(List.of());
    http.perform(get(BASE + "/products/" + slug)).andExpect(jsonPath("$.purchasable").value(false));
    pay(buyer, path, displayPrice, "TIMEOUT")
      .andExpect(jsonPath("$.paymentStatus").value("PAID"))
      .andExpect(jsonPath("$.deliveryStatus").value("UNKNOWN"));
    pay(buyer, path, displayPrice, "SUCCESS")
      .andExpect(jsonPath("$.deliveryStatus").value("UNKNOWN"))
      .andExpect(jsonPath("$.payments.length()").value(1));
    write(post(ADMIN + "/orders/" + no + "/complete"), admin, Map.of("content", "测试完成"))
      .andExpect(status().isConflict());

    sql.update("update shop_orders set check_after=now()-interval '1 second' where order_no=?", UUID.fromString(no));
    orders.checkSupplierOrders();
    http.perform(get(path).session(buyer)).andExpect(jsonPath("$.deliveryStatus").value("MANUAL_REVIEW"));
    write(post(ADMIN + "/orders/" + no + "/complete"), buyer, Map.of("content", "越权"))
      .andExpect(status().isForbidden());
    write(post(ADMIN + "/orders/" + no + "/complete"), admin, Map.of("content", "测试完成"))
      .andExpect(jsonPath("$.status").value("COMPLETED"))
      .andExpect(jsonPath("$.content").value("测试完成"));
    supplier.syncItems(List.of(initial));
    http.perform(get(BASE + "/products/" + slug)).andExpect(jsonPath("$.skus[0].stock").value(0));
  }

  @Test
  void inventoryReservesAndAssignsEachTestCodeOnce() throws Exception {
    var buyer = login("m3_license", "USER");
    var admin = login("m3_stock", "ADMIN");
    product("m3-license", "LICENSE_KEY", 3);
    var inventory = Map.of("slug", "m3-license", "skuName", SKU, "codes", List.of("TEST-A", "TEST-B"));
    write(post(ADMIN + "/inventory"), buyer, inventory).andExpect(status().isForbidden());
    write(post(ADMIN + "/inventory"), admin, inventory).andExpect(status().isNoContent());
    String first = newOrderPath(buyer, "m3-license");
    String second = newOrderPath(buyer, "m3-license");
    write(post(ORDER), buyer, checkout("m3-license", Map.of())).andExpect(status().isConflict());
    write(post(first + "/cancel"), buyer, null).andExpect(jsonPath("$.status").value("CANCELLED"));
    String replacement = newOrderPath(buyer, "m3-license");
    pay(buyer, replacement, PRICE, "SUCCESS").andExpect(jsonPath("$.content").value("TEST-A"));
    pay(buyer, second, PRICE, "SUCCESS").andExpect(jsonPath("$.content").value("TEST-B"));
    pay(buyer, second, PRICE, "SUCCESS").andExpect(jsonPath("$.content").value("TEST-B"));
    write(post(ADMIN + "/inventory"), admin, inventory).andExpect(status().isConflict());
    http.perform(get(ADMIN + "/inventory").session(admin))
      .andExpect(jsonPath("$[?(@.slug == 'm3-license')].available", hasItem(0)))
      .andExpect(jsonPath("$[?(@.slug == 'm3-license')].used", hasItem(2)));
  }

  @Test
  void manualDeliveryWaitsForPaidOrder() throws Exception {
    var buyer = login("m3_manual", "USER");
    var admin = login("m3_fulfill", "ADMIN");
    product("m3-manual", "MANUAL", 1);
    String path = newOrderPath(buyer, "m3-manual");
    String complete = ADMIN + path.substring(BASE.length()) + "/complete";
    var content = Map.of("content", "人工测试交付");
    write(post(complete), admin, content).andExpect(status().isConflict());
    pay(buyer, path, PRICE, "SUCCESS")
      .andExpect(jsonPath("$.status").value("PROCESSING"))
      .andExpect(jsonPath("$.deliveryStatus").value("PROCESSING"));
    write(post(complete), admin, content).andExpect(jsonPath("$.deliveryStatus").value("DELIVERED"));
    write(post(complete), admin, content).andExpect(jsonPath("$.content").value("人工测试交付"));
  }

  @Test
  @Transactional(propagation = Propagation.NOT_SUPPORTED)
  void concurrentBuyersCannotBothReserveLastUnit() throws Exception {
    String suffix = UUID.randomUUID().toString().substring(0, 8);
    String slug = "m3-race-" + suffix;
    String one = "m3_race_a_" + suffix;
    String two = "m3_race_b_" + suffix;
    try (var threads = Executors.newFixedThreadPool(2)) {
      var buyer = login(one, "USER");
      var other = login(two, "USER");
      product(slug, "DOWNLOAD", 1);
      var start = new CountDownLatch(1);
      var first = threads.submit(() -> reserveAfter(start, buyer, slug));
      var second = threads.submit(() -> reserveAfter(start, other, slug));
      start.countDown();
      assertThat(List.of(first.get(10, TimeUnit.SECONDS), second.get(10, TimeUnit.SECONDS)))
        .containsExactlyInAnyOrder(200, 409);
      assertThat(sql.queryForObject("select count(*) from shop_orders where slug=?", Long.class, slug)).isOne();
    } finally {
      sql.update("delete from order_events where order_no in (select order_no from shop_orders where slug=?)", slug);
      sql.update("delete from shop_orders where slug=?", slug);
      sql.update("delete from products where slug=?", slug);
      sql.update("delete from users where username in (?,?)", one, two);
    }
  }

  private int reserveAfter(CountDownLatch start, MockHttpSession buyer, String slug) throws Exception {
    if (!start.await(5, TimeUnit.SECONDS)) throw new IllegalStateException("并发测试未启动");
    return write(post(ORDER), buyer, checkout(slug, Map.of())).andReturn().getResponse().getStatus();
  }

  private HongyuCommodity commodity(BigDecimal price) {
    return new HongyuCommodity("m3-it", "测试商品", price, null, "测试目录", List.of(),
      0, "有货", true, List.of());
  }

  private String newOrderPath(MockHttpSession buyer, String slug) throws Exception {
    return ORDER + "/" + result(write(post(ORDER), buyer, checkout(slug, Map.of()))).get("orderNo").asText();
  }

  private long product(String slug, String type, int stock) {
    long id = sql.queryForObject("""
      insert into products(category_id,slug,title,summary,description,source_type,pricing_type,delivery_type,status)
      values (2,?,'测试商品','测试商品','','SELF','FIXED',?,'PUBLISHED') returning id
      """, Long.class, slug, type);
    sql.update("insert into product_skus(product_id,name,price,stock) values (?,?,?,?)", id, SKU, PRICE, stock);
    return id;
  }

  private long skuId(long productId) {
    return sql.queryForObject("select id from product_skus where product_id=?", Long.class, productId);
  }

  private Map<String, Object> productInput(String slug, String type, int stock, String title, BigDecimal price) {
    var input = new HashMap<String, Object>(Map.of(
      "categoryId", 2, "slug", slug, "title", title, "summary", title, "description", "",
      "sourceType", "SELF", "pricingType", "FIXED", "deliveryType", type, "status", "PUBLISHED",
      "skus", List.of(Map.of("name", SKU, "stock", stock, "price", price))
    ));
    input.put("images", List.of());
    return input;
  }

  private Map<String, Object> checkout(String slug, Map<String, ?> fields) {
    return new HashMap<>(Map.of("slug", slug, "skuName", SKU, "expectedPrice", PRICE,
      "contact", "buyer@example.test", "fields", fields, "requestId", UUID.randomUUID().toString()));
  }

  private ResultActions pay(MockHttpSession buyer, String path, BigDecimal amount, String scenario) throws Exception {
    return write(post(path + "/pay"), buyer, Map.of("amount", amount, "scenario", scenario));
  }

  private JsonNode result(ResultActions action) throws Exception {
    return json.readTree(action.andExpect(status().isOk()).andReturn().getResponse().getContentAsByteArray());
  }

  private MockHttpSession login(String name, String role) throws Exception {
    String password = UUID.randomUUID().toString();
    sql.update("insert into users(username,password_hash,role) values (?,?,?)", name, encoder.encode(password), role);
    var login = write(post(BASE + "/auth/login"), new MockHttpSession(), Map.of("username", name, "password", password))
      .andExpect(status().isOk()).andReturn();
    return (MockHttpSession) login.getRequest().getSession(false);
  }

  private ResultActions write(MockHttpServletRequestBuilder req, MockHttpSession session, Object body) throws Exception {
    var csrf = result(http.perform(get(BASE + "/auth/csrf").session(session))).get("token").asText();
    req.session(session).header("X-CSRF-TOKEN", csrf);
    if (body != null) req.contentType("application/json").content(json.writeValueAsBytes(body));
    return http.perform(req);
  }
}

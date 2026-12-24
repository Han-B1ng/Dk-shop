package com.hanb1ng.shop.analytics;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.transaction.annotation.Transactional;

@SpringBootTest(
  properties = "spring.datasource.url=jdbc:postgresql://localhost:${SHOP_DB_PORT:15432}/shop_test"
)
@AutoConfigureMockMvc
@Transactional
class AnalyticsAndFinanceApiTest {

  @Autowired
  MockMvc http;

  @Autowired
  ObjectMapper json;

  @Autowired
  JdbcTemplate db;

  @Autowired
  BCryptPasswordEncoder encoder;

  @Autowired
  AnalyticsService analyticsService;

  static final String BASE = "/api/v1";
  static final String BROWSER_UA =
    "Mozilla/5.0 (Macintosh; Intel Mac OS X 10_15_7) AppleWebKit/537.36 Chrome/131.0.0.0 Safari/537.36";

  @BeforeEach
  void reset() {
    analyticsService.clearRateLimitForTests();
  }

  MockHttpServletRequestBuilder write(
    MockHttpServletRequestBuilder req,
    MockHttpSession session,
    String body
  ) throws Exception {
    var response = http
      .perform(get(BASE + "/auth/csrf").session(session))
      .andExpect(status().isOk())
      .andReturn()
      .getResponse();
    var token = json.readTree(response.getContentAsByteArray()).get("token").asText();
    return req.session(session).header("X-CSRF-TOKEN", token).contentType("application/json").content(body);
  }

  MockHttpSession login(boolean admin) throws Exception {
    var session = new MockHttpSession();
    String name = (admin ? "afadmin_" : "afuser_") + UUID.randomUUID().toString().substring(0, 6);
    String password = UUID.randomUUID().toString();
    String body = json.writeValueAsString(Map.of("username", name, "password", password));
    if (admin) {
      db.update(
        "insert into users(username,password_hash,role) values (?,?,'ADMIN')",
        name,
        encoder.encode(password)
      );
    } else {
      http.perform(write(post(BASE + "/auth/register"), session, body)).andExpect(status().isCreated());
    }
    var result = http
      .perform(write(post(BASE + "/auth/login"), session, body))
      .andExpect(status().isOk())
      .andReturn();
    return (MockHttpSession) result.getRequest().getSession(false);
  }

  @Test
  void analyticsTrackingDeduplicatesUvFiltersBotsAndAggregatesProducts() throws Exception {
    // 1. Public tracking without CSRF returns 204
    String pv1 = """
      {"eventType":"PAGE_VIEW","route":"home","referrerHost":"hanb1ng.com"}
      """;
    String pv2 = """
      {"eventType":"PAGE_VIEW","route":"products","referrerHost":"hanb1ng.com"}
      """;
    http
      .perform(
        post(BASE + "/analytics/event")
          .contentType("application/json")
          .header("X-Forwarded-For", "203.0.113.10")
          .header("User-Agent", BROWSER_UA)
          .content(pv1)
      )
      .andExpect(status().isNoContent());

    // Same visitor second page view -> PV +1, UV unchanged
    http
      .perform(
        post(BASE + "/analytics/event")
          .contentType("application/json")
          .header("X-Forwarded-For", "203.0.113.10")
          .header("User-Agent", BROWSER_UA)
          .content(pv2)
      )
      .andExpect(status().isNoContent());

    // Second distinct visitor -> PV +1, UV +1
    http
      .perform(
        post(BASE + "/analytics/event")
          .contentType("application/json")
          .header("X-Forwarded-For", "203.0.113.11")
          .header("User-Agent", BROWSER_UA)
          .content("""
            {"eventType":"PAGE_VIEW","route":"services","referrerHost":"www.google.com"}
            """)
      )
      .andExpect(status().isNoContent());

    // Bot UAs return 204 but are NOT recorded
    for (String botUa : new String[] { "curl/8.4.0", "Googlebot/2.1", "python-requests/2.31.0" }) {
      http
        .perform(
          post(BASE + "/analytics/event")
            .contentType("application/json")
            .header("X-Forwarded-For", "203.0.113.99")
            .header("User-Agent", botUa)
            .content(pv1)
        )
        .andExpect(status().isNoContent());
    }

    // Product views and inquiry clicks
    http
      .perform(
        post(BASE + "/analytics/event")
          .contentType("application/json")
          .header("X-Forwarded-For", "203.0.113.10")
          .header("User-Agent", BROWSER_UA)
          .content("""
            {"eventType":"PRODUCT_VIEW","route":"detail","productSlug":"agent","productTitle":"AI 客服定制"}
            """)
      )
      .andExpect(status().isNoContent());

    http
      .perform(
        post(BASE + "/analytics/event")
          .contentType("application/json")
          .header("X-Forwarded-For", "203.0.113.10")
          .header("User-Agent", BROWSER_UA)
          .content("""
            {"eventType":"INQUIRY_CLICK","route":"detail","productSlug":"agent","productTitle":"AI 客服定制"}
            """)
      )
      .andExpect(status().isNoContent());

    // Verify no plaintext IP is stored in analytics_daily_visitors
    var hashes = db.queryForList("select visitor_hash from analytics_daily_visitors", String.class);
    assertThat(hashes).hasSize(2);
    assertThat(hashes).allSatisfy(h -> {
      assertThat(h).hasSize(64);
      assertThat(h).doesNotContain("203.0.113");
    });

    // Non-admin gets 403; unauthenticated gets 401
    http.perform(get(BASE + "/admin/analytics/overview")).andExpect(status().isUnauthorized());
    var normalUser = login(false);
    http.perform(get(BASE + "/admin/analytics/overview").session(normalUser)).andExpect(status().isForbidden());

    // Admin overview check
    var admin = login(true);
    http
      .perform(get(BASE + "/admin/analytics/overview").param("days", "7").session(admin))
      .andExpect(status().isOk())
      .andExpect(jsonPath("$.days").value(7))
      .andExpect(jsonPath("$.todayPv").value(3))
      .andExpect(jsonPath("$.todayUv").value(2))
      .andExpect(jsonPath("$.totalPv").value(3))
      .andExpect(jsonPath("$.totalUv").value(2))
      .andExpect(jsonPath("$.dailyTrend.length()").value(7))
      .andExpect(jsonPath("$.sources[0].source").value("hanb1ng.com"))
      .andExpect(jsonPath("$.sources[0].pv").value(2))
      .andExpect(jsonPath("$.topProducts[0].productSlug").value("agent"))
      .andExpect(jsonPath("$.topProducts[0].views").value(1))
      .andExpect(jsonPath("$.topProducts[0].inquiryClicks").value(1));

    http
      .perform(get(BASE + "/admin/analytics/overview").param("days", "30").session(admin))
      .andExpect(status().isOk())
      .andExpect(jsonPath("$.days").value(30))
      .andExpect(jsonPath("$.dailyTrend.length()").value(30));
  }

  @Test
  void financeLedgerBigDecimalProfitMonthlySummaryAndAdminIsolation() throws Exception {
    var normalUser = login(false);
    http.perform(get(BASE + "/admin/finance/summary").session(normalUser)).andExpect(status().isForbidden());
    http.perform(get(BASE + "/admin/finance/records").session(normalUser)).andExpect(status().isForbidden());
    http
      .perform(get(BASE + "/admin/finance/product-presets").session(normalUser))
      .andExpect(status().isForbidden());

    var admin = login(true);
    LocalDate today = LocalDate.now(ZoneId.of("Asia/Shanghai"));
    String todayStr = today.toString();
    String currentMonth = today.format(DateTimeFormatter.ofPattern("yyyy-MM"));

    // 1. Create SALE_INCOME record: 199.90 - 120.55 - 2.35 = 77.00
    String saleBody = """
      {
        "recordDate": "%s",
        "recordType": "SALE_INCOME",
        "category": "AI_GOODS",
        "title": "ChatGPT Plus 独享月卡",
        "productSlug": "chatgpt-plus",
        "customerContact": "@alice",
        "revenueAmount": 199.90,
        "costAmount": 120.55,
        "feeAmount": 2.35,
        "paymentMethod": "WECHAT",
        "note": "私信成交"
      }
      """.formatted(todayStr);

    var createdSale = http
      .perform(write(post(BASE + "/admin/finance/records"), admin, saleBody))
      .andExpect(status().isCreated())
      .andExpect(jsonPath("$.recordNo", startsWith("FIN-")))
      .andExpect(jsonPath("$.netProfit").value(77.0))
      .andReturn();
    long saleId = json.readTree(createdSale.getResponse().getContentAsByteArray()).get("id").asLong();

    // 2. Create REFUND record: -(25.00 + 0 + 0) = -25.00
    String refundBody = """
      {
        "recordDate": "%s",
        "recordType": "REFUND",
        "category": "AI_GOODS",
        "title": "部分退款",
        "revenueAmount": 25.00,
        "costAmount": 0.00,
        "feeAmount": 0.00,
        "paymentMethod": "WECHAT"
      }
      """.formatted(todayStr);

    var createdRefund = http
      .perform(write(post(BASE + "/admin/finance/records"), admin, refundBody))
      .andExpect(status().isCreated())
      .andExpect(jsonPath("$.netProfit").value(-25.0))
      .andReturn();
    long refundId = json.readTree(createdRefund.getResponse().getContentAsByteArray()).get("id").asLong();

    // 3. Summary check: revenue=199.90, cost=120.55, fee=2.35, refund=25.00, netProfit=52.00
    http
      .perform(get(BASE + "/admin/finance/summary").param("months", "6").session(admin))
      .andExpect(status().isOk())
      .andExpect(jsonPath("$.currentMonth.orderCount").value(1))
      .andExpect(jsonPath("$.currentMonth.revenue").value(199.9))
      .andExpect(jsonPath("$.currentMonth.cost").value(120.55))
      .andExpect(jsonPath("$.currentMonth.fee").value(2.35))
      .andExpect(jsonPath("$.currentMonth.refund").value(25.0))
      .andExpect(jsonPath("$.currentMonth.netProfit").value(52.0))
      .andExpect(jsonPath("$.monthlyReport.length()").value(6))
      .andExpect(jsonPath("$.monthlyReport[0].month").value(currentMonth))
      .andExpect(jsonPath("$.byCategory[0].category").value("AI_GOODS"));

    // 4. Dashboard includes todayPv/todayUv/monthRevenue/monthNetProfit
    http
      .perform(get(BASE + "/admin/dashboard").session(admin))
      .andExpect(status().isOk())
      .andExpect(jsonPath("$.todayPv").isNumber())
      .andExpect(jsonPath("$.todayUv").isNumber())
      .andExpect(jsonPath("$.monthRevenue").value(199.9))
      .andExpect(jsonPath("$.monthNetProfit").value(52.0));

    // 5. Filter records by month & type
    http
      .perform(
        get(BASE + "/admin/finance/records")
          .param("month", currentMonth)
          .param("type", "SALE_INCOME")
          .session(admin)
      )
      .andExpect(status().isOk())
      .andExpect(jsonPath("$.total").value(1))
      .andExpect(jsonPath("$.items[0].id").value(saleId));

    // 6. Update sale record and verify netProfit recalculated
    String updatedSaleBody = """
      {
        "recordDate": "%s",
        "recordType": "SALE_INCOME",
        "category": "AI_GOODS",
        "title": "ChatGPT Plus 独享月卡（已调价）",
        "revenueAmount": 210.00,
        "costAmount": 120.00,
        "feeAmount": 0.00,
        "paymentMethod": "ALIPAY"
      }
      """.formatted(todayStr);

    http
      .perform(write(put(BASE + "/admin/finance/records/" + saleId), admin, updatedSaleBody))
      .andExpect(status().isOk())
      .andExpect(jsonPath("$.netProfit").value(90.0))
      .andExpect(jsonPath("$.paymentMethod").value("ALIPAY"));

    // 7. Product presets returns published products
    http
      .perform(get(BASE + "/admin/finance/product-presets").session(admin))
      .andExpect(status().isOk())
      .andExpect(jsonPath("$", isA(java.util.List.class)));

    // 8. Delete refund record
    http
      .perform(write(delete(BASE + "/admin/finance/records/" + refundId), admin, ""))
      .andExpect(status().isNoContent());

    http
      .perform(get(BASE + "/admin/finance/records").param("month", currentMonth).session(admin))
      .andExpect(status().isOk())
      .andExpect(jsonPath("$.total").value(1));
  }
}

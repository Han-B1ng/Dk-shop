package com.hanb1ng.shop.ops;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

import com.fasterxml.jackson.databind.ObjectMapper;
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
class OpsApiTest {

  @Autowired
  MockMvc http;

  @Autowired
  ObjectMapper json;

  @Autowired
  JdbcTemplate db;

  @Autowired
  BCryptPasswordEncoder encoder;

  @Autowired
  ServiceRequestService serviceRequestService;

  static final String BASE = "/api/v1";

  @BeforeEach
  void resetRateLimits() {
    serviceRequestService.clearRateLimitForTests();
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
    String name = (admin ? "opsadmin_" : "opsuser_") + UUID.randomUUID().toString().substring(0, 6);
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
  void serviceRequestLifecycleAndSecurity() throws Exception {
    var guestSession = new MockHttpSession();
    String payload = """
    {
      "productSlug": "agent",
      "serviceTitle": "定制 AI 客服助手",
      "contactInfo": "  @Guest_Test  ",
      "budgetRange": "3000-5000",
      "expectedTimeline": "2 周内",
      "detail": "需要接入自有知识库并支持工单流转与邮件提醒。"
    }
    """;

    // CSRF is enforced on public POST
    http
      .perform(post(BASE + "/service-requests").contentType("application/json").content(payload))
      .andExpect(status().isForbidden());

    var createdRes = http
      .perform(write(post(BASE + "/service-requests"), guestSession, payload))
      .andExpect(status().isCreated())
      .andExpect(header().string("Cache-Control", containsString("no-store")))
      .andExpect(jsonPath("$.requestNo").value(org.hamcrest.Matchers.startsWith("SR-")))
      .andExpect(jsonPath("$.status").value("PENDING"))
      .andReturn();
    String requestNo = json.readTree(createdRes.getResponse().getContentAsByteArray()).get("requestNo").asText();

    // Wrong contact must return 404 (no enumeration)
    http
      .perform(get(BASE + "/service-requests/lookup").param("requestNo", requestNo).param("contact", "@wrong"))
      .andExpect(status().isNotFound());

    // Exact contact (case/whitespace insensitive) returns public view without internalNote
    var lookupRes = http
      .perform(get(BASE + "/service-requests/lookup").param("requestNo", requestNo).param("contact", "@guest_test"))
      .andExpect(status().isOk())
      .andExpect(header().string("Cache-Control", containsString("no-store")))
      .andExpect(jsonPath("$.requestNo").value(requestNo))
      .andExpect(jsonPath("$.status").value("PENDING"))
      .andReturn();
    assertThat(lookupRes.getResponse().getContentAsString())
      .doesNotContain("internalNote", "budgetRange", "expectedTimeline");
    assertThat(db.queryForObject(
      "select budget_range is null and expected_timeline is null from service_requests where request_no = ?",
      Boolean.class, requestNo
    )).isTrue();

    // /mine requires authentication
    http.perform(get(BASE + "/service-requests/mine")).andExpect(status().isUnauthorized());

    // Admin can list, update with adminReply & internalNote
    var admin = login(true);
    var adminList = http
      .perform(get(BASE + "/admin/service-requests").param("status", "PENDING").session(admin))
      .andExpect(status().isOk())
      .andExpect(jsonPath("$.total").value(org.hamcrest.Matchers.greaterThanOrEqualTo(1)))
      .andExpect(jsonPath("$.items[0].budgetRange").doesNotHaveJsonPath())
      .andExpect(jsonPath("$.items[0].expectedTimeline").doesNotHaveJsonPath())
      .andReturn();
    long reqId = json
      .readTree(adminList.getResponse().getContentAsByteArray())
      .get("items")
      .get(0)
      .get("id")
      .asLong();

    String updateBody = """
    {
      "status": "QUOTED",
      "adminReply": "初步评估工期 10 天，报价 4200 元。",
      "internalNote": "SECRET_INTERNAL_MARGIN_NOTE"
    }
    """;
    http
      .perform(write(put(BASE + "/admin/service-requests/" + reqId), admin, updateBody))
      .andExpect(status().isOk())
      .andExpect(jsonPath("$.status").value("QUOTED"))
      .andExpect(jsonPath("$.internalNote").value("SECRET_INTERNAL_MARGIN_NOTE"));

    // Public lookup sees adminReply but NEVER internalNote
    var afterUpdate = http
      .perform(get(BASE + "/service-requests/lookup").param("requestNo", requestNo).param("contact", "@guest_test"))
      .andExpect(status().isOk())
      .andExpect(jsonPath("$.status").value("QUOTED"))
      .andExpect(jsonPath("$.adminReply").value("初步评估工期 10 天，报价 4200 元。"))
      .andReturn();
    assertThat(afterUpdate.getResponse().getContentAsString()).doesNotContain("SECRET_INTERNAL_MARGIN_NOTE");

    // Authenticated user submission appears in /mine
    var user = login(false);
    http
      .perform(write(post(BASE + "/service-requests"), user, """
        {"serviceTitle":"定制 AI 客服助手","contactInfo":"@owner","detail":"需要接入现有知识库。"}
        """))
      .andExpect(status().isCreated());
    http
      .perform(get(BASE + "/service-requests/mine").session(user))
      .andExpect(status().isOk())
      .andExpect(header().string("Cache-Control", containsString("no-store")))
      .andExpect(jsonPath("$.length()").value(1))
      .andExpect(jsonPath("$[0].budgetRange").doesNotHaveJsonPath())
      .andExpect(jsonPath("$[0].expectedTimeline").doesNotHaveJsonPath());
  }

  @Test
  void serviceRequestIpRateLimit() throws Exception {
    var session = new MockHttpSession();
    String payload = """
    {
      "serviceTitle": "频控测试需求",
      "contactInfo": "rate@example.com",
      "detail": "用于测试单 IP 每小时最多提交 8 次需求单的防刷保护。"
    }
    """;
    for (int i = 0; i < 8; i++) {
      http
        .perform(
          write(post(BASE + "/service-requests"), session, payload).header("X-Forwarded-For", "198.51.100.7")
        )
        .andExpect(status().isCreated());
    }
    http
      .perform(
        write(post(BASE + "/service-requests"), session, payload).header("X-Forwarded-For", "198.51.100.7")
      )
      .andExpect(status().isTooManyRequests());
  }

  @Test
  void adminDashboardAndNotifyTest() throws Exception {
    var admin = login(true);
    http
      .perform(get(BASE + "/admin/dashboard").session(admin))
      .andExpect(status().isOk())
      .andExpect(jsonPath("$.publishedProducts.total").isNumber())
      .andExpect(jsonPath("$.pendingTickets").isNumber())
      .andExpect(jsonPath("$.pendingServiceRequests").isNumber())
      .andExpect(jsonPath("$.humanSupportSessions").isNumber())
      .andExpect(jsonPath("$.invertedProducts").isArray())
      .andExpect(jsonPath("$.opsStatus.emailConfigured").value(false))
      .andExpect(jsonPath("$.opsStatus.scheduledSyncEnabled").value(false));

    http
      .perform(write(post(BASE + "/admin/ops/notify-test"), admin, "{}"))
      .andExpect(status().isOk())
      .andExpect(jsonPath("$.dispatched").value(false));

    // Cooldown enforces 429 on immediate repeat
    http
      .perform(write(post(BASE + "/admin/ops/notify-test"), admin, "{}"))
      .andExpect(status().isTooManyRequests());
  }

  @Test
  void robotsAndSitemapArePublicAndValid() throws Exception {
    http
      .perform(get("/robots.txt"))
      .andExpect(status().isOk())
      .andExpect(content().contentTypeCompatibleWith("text/plain"))
      .andExpect(content().string(containsString("Disallow: /admin/")))
      .andExpect(content().string(containsString("Sitemap: https://shop.hanb1ng.com/sitemap.xml")));

    http
      .perform(get("/sitemap.xml"))
      .andExpect(status().isOk())
      .andExpect(content().contentTypeCompatibleWith("application/xml"))
      .andExpect(content().string(containsString("<urlset xmlns=\"http://www.sitemaps.org/schemas/sitemap/0.9\">")))
      .andExpect(content().string(containsString("https://shop.hanb1ng.com/services")))
      .andExpect(content().string(containsString("https://shop.hanb1ng.com/products/agent")));
  }
}

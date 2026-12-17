package com.hanb1ng.shop.pricing;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.hanb1ng.shop.supplier.HongyuClient;
import com.hanb1ng.shop.supplier.HongyuClient.HongyuCommodity;
import com.hanb1ng.shop.supplier.SupplierSyncService;
import java.math.BigDecimal;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.transaction.annotation.Transactional;

@SpringBootTest(
  properties = "spring.datasource.url=jdbc:postgresql://localhost:${SHOP_DB_PORT:15432}/shop_test"
)
@AutoConfigureMockMvc
@Transactional
class PricingApiTest {

  @Autowired
  MockMvc http;

  @Autowired
  ObjectMapper json;

  @Autowired
  JdbcTemplate db;

  @Autowired
  BCryptPasswordEncoder encoder;

  @Autowired
  SupplierSyncService syncService;

  @MockitoBean
  HongyuClient hongyuClient;

  static final String BASE = "/api/v1";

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

  MockHttpSession loginAdmin() throws Exception {
    var session = new MockHttpSession();
    String name = "priceadmin_" + UUID.randomUUID().toString().substring(0, 8);
    String password = UUID.randomUUID().toString();
    db.update(
      "insert into users(username,password_hash,role) values (?,?,'ADMIN')",
      name,
      encoder.encode(password)
    );
    String body = json.writeValueAsString(Map.of("username", name, "password", password));
    var result = http
      .perform(write(post(BASE + "/auth/login"), session, body))
      .andExpect(status().isOk())
      .andReturn();
    return (MockHttpSession) result.getRequest().getSession(false);
  }

  @Test
  void tieredMarkupRulesSyncPreservationAndPublicIsolation() throws Exception {
    List<HongyuCommodity> feed = List.of(
      new HongyuCommodity(
        "51",
        "ChatGPT Plus 官方直充月卡",
        new BigDecimal("115.00"),
        "https://example.org/chatgpt.png",
        "OpenAI",
        List.of("官方直充"),
        0,
        "有货",
        true,
        List.of()
      ),
      new HongyuCommodity(
        "46",
        "Claude Pro 成品账号 月卡",
        new BigDecimal("135.00"),
        "https://example.org/claude.png",
        "Claude",
        List.of("成品号"),
        0,
        "有货",
        true,
        List.of()
      )
    );
    when(hongyuClient.fetchPublicCatalog(anyBoolean())).thenReturn(feed);
    syncService.sync(true);

    // 1. Verify initial pricing: chatgpt-plus is 125.00 (pinned FIXED_PRICE), claude-pro is 135 + 10 = 145.00
    var chatgptPublicRes = http
      .perform(get(BASE + "/products/chatgpt-plus"))
      .andExpect(status().isOk())
      .andExpect(jsonPath("$.skus[0].price").value(125.0))
      .andReturn();
    JsonNode chatgptPublic = json.readTree(chatgptPublicRes.getResponse().getContentAsByteArray());
    assertThat(chatgptPublic.properties().stream().map(Map.Entry::getKey)).doesNotContain(
      "basePrice",
      "referencePrice",
      "priceRuleMode",
      "priceRuleValue",
      "ruleMode",
      "ruleValue",
      "costInverted"
    );
    assertThat(chatgptPublic.get("skus").get(0).properties().stream().map(Map.Entry::getKey)).doesNotContain(
      "basePrice",
      "referencePrice",
      "priceRuleMode",
      "priceRuleValue",
      "ruleMode",
      "ruleValue",
      "costInverted"
    );

    http
      .perform(get(BASE + "/products/claude-pro"))
      .andExpect(status().isOk())
      .andExpect(jsonPath("$.skus[0].price").value(145.0));

    // 2. Unauthenticated user cannot access admin pricing endpoints
    http.perform(get(BASE + "/admin/pricing/settings")).andExpect(status().isUnauthorized());
    http.perform(get(BASE + "/admin/pricing/products")).andExpect(status().isUnauthorized());

    // 3. Admin verifies global default (+10.00) and updates global default to +15.00
    var admin = loginAdmin();
    http
      .perform(get(BASE + "/admin/pricing/settings").session(admin))
      .andExpect(status().isOk())
      .andExpect(jsonPath("$.defaultMode").value("FIXED_MARKUP"))
      .andExpect(jsonPath("$.defaultValue").value(10.0));

    String updateGlobal = json.writeValueAsString(
      Map.of("defaultMode", "FIXED_MARKUP", "defaultValue", 15.00, "minMarkup", 0.00)
    );
    http
      .perform(write(put(BASE + "/admin/pricing/settings"), admin, updateGlobal))
      .andExpect(status().isOk())
      .andExpect(jsonPath("$.settings.defaultValue").value(15.0))
      .andExpect(jsonPath("$.recalculatedProducts").value(1));

    // chatgpt-plus stays pinned at 125.00; claude-pro (INHERIT) updates to 135 + 15 = 150.00
    http
      .perform(get(BASE + "/products/chatgpt-plus"))
      .andExpect(status().isOk())
      .andExpect(jsonPath("$.skus[0].price").value(125.0));
    http
      .perform(get(BASE + "/products/claude-pro"))
      .andExpect(status().isOk())
      .andExpect(jsonPath("$.skus[0].price").value(150.0));

    // 4. Fetch pricing list (chatgpt-plus sorted first) and test product-level + SKU-level overrides
    var listRes = http
      .perform(get(BASE + "/admin/pricing/products").session(admin))
      .andExpect(status().isOk())
      .andExpect(jsonPath("$[0].slug").value("chatgpt-plus"))
      .andExpect(jsonPath("$[0].ruleMode").value("FIXED_PRICE"))
      .andExpect(jsonPath("$[0].ruleValue").value(125.0))
      .andReturn();
    JsonNode list = json.readTree(listRes.getResponse().getContentAsByteArray());
    JsonNode claudeNode = list.get(1);
    long claudeId = claudeNode.get("productId").asLong();
    long claudeSkuId = claudeNode.get("skus").get(0).get("id").asLong();

    // Product-level PERCENT_MARKUP (+20% => 162.00), SKU-level FIXED_MARKUP (+25.00 => 160.00, SKU wins!)
    String updateClaude = json.writeValueAsString(
      Map.of(
        "ruleMode",
        "PERCENT_MARKUP",
        "ruleValue",
        20.00,
        "skus",
        List.of(Map.of("id", claudeSkuId, "ruleMode", "FIXED_MARKUP", "ruleValue", 25.00))
      )
    );
    http
      .perform(write(put(BASE + "/admin/pricing/products/" + claudeId), admin, updateClaude))
      .andExpect(status().isOk())
      .andExpect(jsonPath("$.estimatedDisplayPrice").value(162.0))
      .andExpect(jsonPath("$.skus[0].displayPrice").value(160.0));

    http
      .perform(get(BASE + "/products/claude-pro"))
      .andExpect(status().isOk())
      .andExpect(jsonPath("$.skus[0].price").value(160.0));

    // 5. Repeat supplier sync with new upstream prices: rules are preserved!
    // chatgpt-plus cost rises to 130.00 (> 125.00) -> costInverted = true, display stays 125.00
    // claude-pro cost rises to 140.00 -> SKU rule +25.00 => 165.00
    when(hongyuClient.fetchPublicCatalog(anyBoolean())).thenReturn(
      List.of(
        new HongyuCommodity(
          "51",
          "ChatGPT Plus 官方直充月卡",
          new BigDecimal("130.00"),
          "https://example.org/chatgpt.png",
          "OpenAI",
          List.of("官方直充"),
          0,
          "有货",
          true,
          List.of()
        ),
        new HongyuCommodity(
          "46",
          "Claude Pro 成品账号 月卡",
          new BigDecimal("140.00"),
          "https://example.org/claude.png",
          "Claude",
          List.of("成品号"),
          0,
          "有货",
          true,
          List.of()
        )
      )
    );
    syncService.sync(true);

    http
      .perform(get(BASE + "/products/chatgpt-plus"))
      .andExpect(status().isOk())
      .andExpect(jsonPath("$.skus[0].price").value(125.0))
      .andExpect(jsonPath("$.purchasable").value(false))
      .andExpect(jsonPath("$.unavailableReason").value("价格校验中，暂不可直购，请私信确认报价"));

    http
      .perform(get(BASE + "/products/claude-pro"))
      .andExpect(status().isOk())
      .andExpect(jsonPath("$.skus[0].price").value(165.0));

    // 6. Reset claude-pro rules back to INHERIT -> falls back to global default (+15.00 => 155.00)
    http
      .perform(write(post(BASE + "/admin/pricing/products/" + claudeId + "/reset"), admin, "{}"))
      .andExpect(status().isOk())
      .andExpect(jsonPath("$.ruleMode").value("INHERIT"))
      .andExpect(jsonPath("$.skus[0].ruleMode").value("INHERIT"))
      .andExpect(jsonPath("$.skus[0].displayPrice").value(155.0));

    http
      .perform(get(BASE + "/products/claude-pro"))
      .andExpect(status().isOk())
      .andExpect(jsonPath("$.skus[0].price").value(155.0));
  }
}

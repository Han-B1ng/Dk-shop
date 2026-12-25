package com.hanb1ng.shop.supplier;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.hanb1ng.shop.supplier.HongyuClient.HongyuCommodity;
import com.hanb1ng.shop.supplier.HongyuClient.RawWidget;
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
class SupplierSyncTest {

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
    String name = "syncadmin_" + UUID.randomUUID().toString().substring(0, 8);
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
  void syncClassifiesGoodsAndRechargeSetsFeaturedAndExposesDynamicSchemaSafely() throws Exception {
    List<HongyuCommodity> mockFeed = List.of(
      new HongyuCommodity(
        "51",
        "🔥ChatGPT Plus 官方直充月卡",
        new BigDecimal("149.00"),
        "https://example.org/chatgpt.png",
        "OpenAI",
        List.of("官方直充"),
        0,
        "有货",
        true,
        List.of(
          new RawWidget("account_email", "OpenAI 邮箱", "email", "请输入注册邮箱", true, List.of()),
          new RawWidget("secret_password", "登录密码", "text", "输入密码", true, List.of())
        )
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
      ),
      new HongyuCommodity(
        "999",
        "Gemini Pro 官方代充 季卡",
        new BigDecimal("299.00"),
        "https://example.org/gemini.png",
        "Google",
        List.of("代充"),
        0,
        "有货",
        true,
        List.of()
      )
    );
    when(hongyuClient.fetchPublicCatalog(anyBoolean())).thenReturn(mockFeed);
    when(hongyuClient.mode()).thenReturn("PUBLIC_FEED");
    when(hongyuClient.isMerchantConfigured()).thenReturn(false);

    var firstSync = syncService.sync(true);
    assertThat(firstSync.created()).isEqualTo(3);
    assertThat(firstSync.updated()).isZero();
    assertThat(firstSync.deactivated()).isZero();

    // 1. Only external_id=51 (chatgpt-plus) is featured
    var featuredRes = http
      .perform(get(BASE + "/products?featured=true"))
      .andExpect(status().isOk())
      .andExpect(jsonPath("$.total").value(1))
      .andExpect(jsonPath("$.items[0].slug").value("chatgpt-plus"))
      .andExpect(jsonPath("$.items[0].featured").value(true))
      .andReturn();
    JsonNode chatgpt = json.readTree(featuredRes.getResponse().getContentAsByteArray()).get("items").get(0);
    assertThat(chatgpt.get("priceSyncedAt").asText()).isNotBlank();
    assertThat(chatgpt.get("attributes").size()).isGreaterThanOrEqualTo(3);
    // List endpoint slims heavy detail-only fields (description, formFields, images)
    assertThat(chatgpt.get("description").asText()).isEmpty();
    assertThat(chatgpt.get("formFields").size()).isZero();

    var chatgptDetailRes = http
      .perform(get(BASE + "/products/chatgpt-plus"))
      .andExpect(status().isOk())
      .andReturn();
    JsonNode chatgptDetail = json.readTree(chatgptDetailRes.getResponse().getContentAsByteArray());
    assertThat(chatgptDetail.get("formFields").size()).isEqualTo(2);
    // Sensitive password field should be marked not required with safe warning placeholder
    assertThat(chatgptDetail.get("formFields").get(1).get("required").asBoolean()).isFalse();
    assertThat(chatgptDetail.get("formFields").get(1).get("placeholder").asText()).contains("主密码");

    // Public response must not expose internal supplier fields
    assertThat(chatgpt.properties().stream().map(Map.Entry::getKey)).doesNotContain(
      "externalId",
      "supplierCode",
      "rawName",
      "extraConfig",
      "remoteActive"
    );

    // 2. Category classification onto the 6 primary categories
    http
      .perform(get(BASE + "/products?category=openai"))
      .andExpect(status().isOk())
      .andExpect(jsonPath("$.total").value(1))
      .andExpect(jsonPath("$.items[0].slug").value("chatgpt-plus"));

    http
      .perform(get(BASE + "/products?category=coding-ai"))
      .andExpect(status().isOk())
      .andExpect(jsonPath("$.total").value(1))
      .andExpect(jsonPath("$.items[0].slug").value("claude-pro"))
      .andExpect(jsonPath("$.items[0].featured").value(false))
      .andExpect(jsonPath("$.items[0].attributes.length()").value(4))
      .andExpect(jsonPath("$.items[0].formFields.length()").value(0));

    http
      .perform(get(BASE + "/products?category=gemini"))
      .andExpect(status().isOk())
      .andExpect(jsonPath("$.total").value(1))
      .andExpect(jsonPath("$.items[0].slug").value("gemini-999"));

    // Shelves endpoint returns grouped shelves in category sort_order
    http
      .perform(get(BASE + "/products/shelves"))
      .andExpect(status().isOk())
      .andExpect(jsonPath("$.shelves.length()").value(org.hamcrest.Matchers.greaterThanOrEqualTo(4)))
      .andExpect(jsonPath("$.shelves[0].category.slug").value("openai"));

    // Recharge item without remote widgets gets default recharge formFields
    http
      .perform(get(BASE + "/products/gemini-999"))
      .andExpect(status().isOk())
      .andExpect(jsonPath("$.formFields.length()").value(2))
      .andExpect(jsonPath("$.formFields[0].key").value("account"))
      .andExpect(jsonPath("$.attributes.length()").value(4));

    // 3. Admin customizes title & featured, preserves extra_config formFields when omitted, and repeat sync does not overwrite them
    var admin = loginAdmin();
    long chatgptId = chatgpt.get("id").asLong();
    long rechargeCatId = chatgpt.get("categoryId").asLong();
    String updateBody = json.writeValueAsString(
      Map.ofEntries(
        Map.entry("categoryId", rechargeCatId),
        Map.entry("slug", "chatgpt-plus"),
        Map.entry("title", "管理员自定义 ChatGPT 标题"),
        Map.entry("summary", "自定义摘要"),
        Map.entry("description", "自定义详情"),
        Map.entry("sourceType", "SUPPLIER"),
        Map.entry("pricingType", "COST_PLUS"),
        Map.entry("deliveryType", "API"),
        Map.entry("status", "PUBLISHED"),
        Map.entry("featured", false),
        Map.entry("skus", List.of(Map.of("name", "月卡", "price", 149.00, "stock", 1))),
        Map.entry("images", List.of())
      )
    );
    http
      .perform(write(put(BASE + "/admin/products/" + chatgptId), admin, updateBody))
      .andExpect(status().isOk())
      .andExpect(jsonPath("$.title").value("管理员自定义 ChatGPT 标题"))
      .andExpect(jsonPath("$.featured").value(false))
      .andExpect(jsonPath("$.formFields.length()").value(2));

    // Repeat sync with updated price: updates SKU price, does NOT overwrite admin title or featured
    List<HongyuCommodity> updatedFeed = List.of(
      new HongyuCommodity(
        "51",
        "🔥ChatGPT Plus 官方直充月卡",
        new BigDecimal("159.00"),
        "https://example.org/chatgpt.png",
        "OpenAI",
        List.of("官方直充"),
        0,
        "有货",
        true,
        List.of()
      ),
      mockFeed.get(1),
      mockFeed.get(2)
    );
    when(hongyuClient.fetchPublicCatalog(anyBoolean())).thenReturn(updatedFeed);

    var secondSync = syncService.sync(true);
    assertThat(secondSync.created()).isZero();
    assertThat(secondSync.updated()).isEqualTo(3);

    http
      .perform(get(BASE + "/products/chatgpt-plus"))
      .andExpect(status().isOk())
      .andExpect(jsonPath("$.title").value("管理员自定义 ChatGPT 标题"))
      .andExpect(jsonPath("$.featured").value(false))
      .andExpect(jsonPath("$.skus[0].price").value(169.0))
      .andExpect(jsonPath("$.formFields.length()").value(2));
  }
}

package com.hanb1ng.shop;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

import com.fasterxml.jackson.databind.ObjectMapper;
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
class ShopApiTest {

  @Autowired
  MockMvc http;

  @Autowired
  ObjectMapper json;

  @Autowired
  JdbcTemplate db;

  @Autowired
  BCryptPasswordEncoder encoder;

  static final String BASE = "/api/v1";
  static final String ADMIN = BASE + "/admin/products";
  static final String PRODUCT = """
  {"categoryId":2,"slug":"api-smoke","title":"测试商品","summary":"接口验证","description":"详情",
  "sourceType":"SELF","pricingType":"FIXED","deliveryType":"MANUAL","status":"DRAFT",
  "skus":[{"name":"单次","price":12.34,"stock":1}],"images":["https://example.org/item.jpg"]}
  """;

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
    String name = admin ? "testadmin" : "testuser";
    String password = java.util.UUID.randomUUID().toString();
    String body = json.writeValueAsString(java.util.Map.of("username", name, "password", password));
    if (admin) db.update(
      "insert into users(username,password_hash,role) values (?,?,'ADMIN')",
      name,
      encoder.encode(password)
    );
    else http.perform(write(post(BASE + "/auth/register"), session, body)).andExpect(status().isCreated());
    var result = http
      .perform(write(post(BASE + "/auth/login"), session, body))
      .andExpect(status().isOk())
      .andExpect(jsonPath("$.admin").value(admin))
      .andReturn();
    return (MockHttpSession) result.getRequest().getSession(false);
  }

  @Test
  void permissionsAndCsrf() throws Exception {
    http.perform(get(ADMIN)).andExpect(status().isUnauthorized());
    http.perform(get(BASE + "/favorites")).andExpect(status().isUnauthorized());
    var user = login(false);
    http.perform(get(ADMIN).session(user)).andExpect(status().isForbidden());
    http.perform(write(post(ADMIN), user, PRODUCT)).andExpect(status().isForbidden());
    http.perform(put(BASE + "/favorites/agent").session(user)).andExpect(status().isForbidden());
    http.perform(write(post(BASE + "/auth/logout"), user, "")).andExpect(status().isNoContent());
    assertThat(user.isInvalid()).isTrue();
  }

  @Test
  void publicationAndFavorites() throws Exception {
    var admin = login(true);
    var user = login(false);
    var created = http
      .perform(write(post(ADMIN), admin, PRODUCT))
      .andExpect(status().isOk())
      .andReturn();
    var id = json.readTree(created.getResponse().getContentAsByteArray()).get("id").asLong();
    String path = ADMIN + "/" + id;
    String detail = BASE + "/products/api-smoke";
    http.perform(get(detail)).andExpect(status().isNotFound());
    http.perform(get(BASE + "/products?q=接口验证")).andExpect(jsonPath("$.total").value(0));
    String published = PRODUCT.replace("DRAFT", "PUBLISHED");
    http.perform(write(put(path), admin, published)).andExpect(status().isOk());
    http
      .perform(get(detail))
      .andExpect(jsonPath("$.purchasable").value(true))
      .andExpect(jsonPath("$.unavailableReason").value(org.hamcrest.Matchers.nullValue()))
      .andExpect(jsonPath("$.images[0]").value("https://example.org/item.jpg"));
    http.perform(write(put(BASE + "/favorites/api-smoke"), user, "")).andExpect(status().isOk());
    http
      .perform(get(BASE + "/favorites").session(user))
      .andExpect(jsonPath("$.items[0].favorite").value(true));
    http.perform(get(BASE + "/favorites").session(admin)).andExpect(jsonPath("$.total").value(0));
    http
      .perform(write(put(path), admin, published.replace("\"stock\":1", "\"stock\":0")))
      .andExpect(jsonPath("$.unavailableReason").value("库存不足"));
    http.perform(write(put(path), admin, PRODUCT.replace("DRAFT", "UNPUBLISHED"))).andExpect(status().isOk());
    http.perform(get(detail)).andExpect(status().isNotFound());
    http.perform(get(BASE + "/favorites").session(user)).andExpect(jsonPath("$.total").value(0));
    http.perform(write(delete(path), admin, "")).andExpect(status().isOk());
    http.perform(get(ADMIN + "/api-smoke").session(admin)).andExpect(status().isNotFound());
  }

  @Test
  void publicContractAndValidation() throws Exception {
    http
      .perform(get(BASE + "/products?size=101"))
      .andExpect(status().isBadRequest())
      .andExpect(jsonPath("$.code").value(400));
    http
      .perform(get(BASE + "/products?services=true&size=1"))
      .andExpect(jsonPath("$.items.length()").value(1))
      .andExpect(jsonPath("$.items[0].sourceType").value("SELF"));
    http
      .perform(get(BASE + "/site/config"))
      .andExpect(jsonPath("$.telegram").value("https://t.me/HAN_B1NG"))
      .andExpect(jsonPath("$.homepage").value("https://hanb1ng.com/"));
    http.perform(get(BASE + "/products/mock-api")).andExpect(status().isNotFound());
    http.perform(get(BASE + "/products/sample-template")).andExpect(status().isNotFound());
    var result = http
      .perform(get(BASE + "/products/agent"))
      .andExpect(status().isOk())
      .andExpect(jsonPath("$.purchasable").value(false))
      .andExpect(jsonPath("$.unavailableReason").isString())
      .andReturn();
    var product = json.readTree(result.getResponse().getContentAsByteArray());
    assertThat(product.properties().stream().map(java.util.Map.Entry::getKey)).containsOnly(
      "id",
      "categoryId",
      "slug",
      "title",
      "summary",
      "iconText",
      "coverImage",
      "deliveryNote",
      "description",
      "sourceType",
      "pricingType",
      "deliveryType",
      "status",
      "skus",
      "images",
      "favorite",
      "featured",
      "attributes",
      "formFields",
      "priceSyncedAt",
      "purchasable",
      "unavailableReason",
      "sortOrder",
      "fulfillmentTag",
      "groupKey",
      "groupTitle",
      "variantLabel",
      "taxonomyLocked",
      "seriesCount",
      "seriesMinPrice",
      "seriesMaxPrice",
      "seriesVariants",
      "siblings"
    );
    var admin = login(true);
    http
      .perform(write(post(ADMIN), admin, PRODUCT.replace("api-smoke", "Bad Slug")))
      .andExpect(status().isBadRequest());
    http
      .perform(write(post(ADMIN), admin, PRODUCT.replace("api-smoke", "agent")))
      .andExpect(status().isConflict());
  }

  @Test
  void categoriesAndPublicSettings() throws Exception {
    var admin = login(true);
    String base = BASE + "/admin/categories";
    String category = """
    {"name":"新增分类","slug":"temp-category"}
    """;
    http.perform(write(post(base), admin, category)).andExpect(status().isOk());
    Long id = db.queryForObject("select id from categories where slug='temp-category'", Long.class);
    http
      .perform(write(put(base + "/" + id), admin, category.replace("新增", "修改")))
      .andExpect(status().isOk());
    http
      .perform(get(BASE + "/categories"))
      .andExpect(jsonPath("$[*].name").value(org.hamcrest.Matchers.hasItem("修改分类")));
    http.perform(write(delete(base + "/" + id), admin, "")).andExpect(status().isOk());
    var site = http
      .perform(get(BASE + "/site/config"))
      .andReturn()
      .getResponse()
      .getContentAsString(java.nio.charset.StandardCharsets.UTF_8);
    http
      .perform(write(put(BASE + "/admin/site/config"), admin, site.replace("Han_B1ng Shop", "联调测试")))
      .andExpect(status().isOk());
    http.perform(get(BASE + "/site/config")).andExpect(jsonPath("$.name").value("联调测试"));
  }
}

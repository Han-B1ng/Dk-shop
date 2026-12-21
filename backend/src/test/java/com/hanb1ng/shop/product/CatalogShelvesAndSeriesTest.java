package com.hanb1ng.shop.product;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.hanb1ng.shop.product.Models.*;
import java.math.BigDecimal;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.annotation.Transactional;

@SpringBootTest(
  properties = "spring.datasource.url=jdbc:postgresql://localhost:${SHOP_DB_PORT:15432}/shop_test"
)
@AutoConfigureMockMvc
@Transactional
class CatalogShelvesAndSeriesTest {

  @Autowired
  MockMvc http;

  @Autowired
  Catalog catalog;

  @Autowired
  JdbcTemplate db;

  @Autowired
  ObjectMapper json;

  @Test
  void classifierMapsRepresentativeProductsAccurately() {
    var plus = ProductTaxonomyClassifier.classify("51", "SUPPLIER", "COST_PLUS", "ChatGPT Plus 官方直充月卡", "", "");
    assertThat(plus.categorySlug()).isEqualTo("openai");
    assertThat(plus.fulfillmentTag()).isEqualTo("RECHARGE");
    assertThat(plus.groupKey()).isEqualTo("chatgpt-plus-family");
    assertThat(plus.sortOrder()).isEqualTo(10);

    var topup = ProductTaxonomyClassifier.classify("100", "SUPPLIER", "COST_PLUS", "ChatGPT 5X 100美刀官方充值", "", "");
    assertThat(topup.categorySlug()).isEqualTo("openai");
    assertThat(topup.groupKey()).isEqualTo("chatgpt-pro-topup");
    assertThat(topup.fulfillmentTag()).isEqualTo("RECHARGE");

    var gmail = ProductTaxonomyClassifier.classify("1069", "SUPPLIER", "COST_PLUS", "Gmail 邮箱 · 有2FA 新号混合IP", "", "");
    assertThat(gmail.categorySlug()).isEqualTo("accounts");
    assertThat(gmail.groupKey()).isEqualTo("gmail-mailboxes");
    assertThat(gmail.variantLabel()).doesNotStartWith("Gmail");

    var grok = ProductTaxonomyClassifier.classify("201", "SUPPLIER", "COST_PLUS", "Grok · X · Cursor 三合一 $30 Premium 月卡", "", "");
    assertThat(grok.categorySlug()).isEqualTo("coding-ai");
    assertThat(grok.groupKey()).isEqualTo("grok-cursor-bundle");
    assertThat(grok.variantLabel()).contains("Premium $30");

    var geminiUltra = ProductTaxonomyClassifier.classify("301", "SUPPLIER", "COST_PLUS", "反重力 Ultra 企业 5x", "", "");
    assertThat(geminiUltra.categorySlug()).isEqualTo("gemini");
    assertThat(geminiUltra.groupKey()).isEqualTo("gemini-ultra-family");

    var kling = ProductTaxonomyClassifier.classify("752", "SUPPLIER", "COST_PLUS", "可灵 AI 标准会员月卡", "", "");
    assertThat(kling.categorySlug()).isEqualTo("creative-office");
    assertThat(kling.groupKey()).isNull();

    var self = ProductTaxonomyClassifier.classify(null, "SELF", "CUSTOM", "网站定制", "", "");
    assertThat(self.categorySlug()).isEqualTo("services");
    assertThat(self.fulfillmentTag()).isEqualTo("CUSTOM");
  }

  @Test
  void shelvesCollapseSeriesAndDetailReturnsSiblings() throws Exception {
    long openaiId = db.queryForObject("select id from categories where slug='openai'", Long.class);
    long accountsId = db.queryForObject("select id from categories where slug='accounts'", Long.class);

    catalog.save(
      null,
      new ProductInput(
        openaiId,
        "test-plus-recharge",
        "ChatGPT Plus 官方直充月卡",
        "直充摘要",
        "G",
        null,
        null,
        "说明",
        Source.SUPPLIER,
        Pricing.FIXED,
        Delivery.API,
        Status.PUBLISHED,
        List.of(new Sku("月卡", new BigDecimal("125.00"), 5)),
        List.of(),
        true,
        List.of(),
        List.of(),
        10,
        FulfillmentTag.RECHARGE,
        "chatgpt-plus-family",
        "ChatGPT Plus / Go 会员系列",
        "Plus 官方直充 · 月卡",
        true
      )
    );

    catalog.save(
      null,
      new ProductInput(
        openaiId,
        "test-plus-finished",
        "GPT Plus 特惠成品月卡",
        "成品摘要",
        "G",
        null,
        null,
        "说明",
        Source.SUPPLIER,
        Pricing.FIXED,
        Delivery.API,
        Status.PUBLISHED,
        List.of(new Sku("月卡", new BigDecimal("99.00"), 5)),
        List.of(),
        false,
        List.of(),
        List.of(),
        20,
        FulfillmentTag.ACCOUNT,
        "chatgpt-plus-family",
        "ChatGPT Plus / Go 会员系列",
        "Plus 特惠成品 · 月卡",
        true
      )
    );

    catalog.save(
      null,
      new ProductInput(
        accountsId,
        "test-gmail-1",
        "Gmail 邮箱 · 2FA 新号",
        "邮箱摘要",
        "Go",
        null,
        null,
        "说明",
        Source.SUPPLIER,
        Pricing.FIXED,
        Delivery.API,
        Status.PUBLISHED,
        List.of(new Sku("单号", new BigDecimal("6.50"), 10)),
        List.of(),
        false,
        List.of(),
        List.of(),
        10,
        FulfillmentTag.ACCOUNT,
        "gmail-mailboxes",
        "Gmail 精选谷歌邮箱系列",
        "2FA 新号",
        false
      )
    );

    // Shelves grouped mode collapses the 2 openai products into 1 series card
    var shelvesRes = http
      .perform(get("/api/v1/products/shelves?grouped=true"))
      .andExpect(status().isOk())
      .andExpect(jsonPath("$.shelves[0].category.slug").value("openai"))
      .andExpect(jsonPath("$.shelves[0].totalProducts").value(2))
      .andExpect(jsonPath("$.shelves[0].cardCount").value(1))
      .andExpect(jsonPath("$.shelves[0].items[0].slug").value("test-plus-recharge"))
      .andExpect(jsonPath("$.shelves[0].items[0].seriesCount").value(2))
      .andExpect(jsonPath("$.shelves[0].items[0].seriesMinPrice").value(99.0))
      .andExpect(jsonPath("$.shelves[0].items[0].seriesMaxPrice").value(125.0))
      .andReturn();
    assertThat(shelvesRes.getResponse().getContentAsString()).contains("ChatGPT Plus / Go 会员系列");

    // Flat mode returns both openai products individually
    http
      .perform(get("/api/v1/products/shelves?grouped=false"))
      .andExpect(status().isOk())
      .andExpect(jsonPath("$.shelves[0].cardCount").value(2));

    // Fulfillment filter keeps only RECHARGE items
    http
      .perform(get("/api/v1/products/shelves?fulfillment=RECHARGE&grouped=true"))
      .andExpect(status().isOk())
      .andExpect(jsonPath("$.shelves[0].category.slug").value("openai"))
      .andExpect(jsonPath("$.shelves[0].totalProducts").value(1))
      .andExpect(jsonPath("$.shelves[0].items[0].slug").value("test-plus-recharge"));

    // Detail endpoint includes siblings for switching
    http
      .perform(get("/api/v1/products/test-plus-recharge"))
      .andExpect(status().isOk())
      .andExpect(jsonPath("$.siblings.length()").value(2))
      .andExpect(jsonPath("$.siblings[0].slug").value("test-plus-recharge"))
      .andExpect(jsonPath("$.siblings[1].slug").value("test-plus-finished"));
  }
}

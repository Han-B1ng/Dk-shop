package com.hanb1ng.shop.product;

import static com.hanb1ng.shop.product.Models.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;

@TestConfiguration
public class PublicCatalogSliceFixtures {

  @Bean
  Catalog testCatalog() {
    Catalog catalog = mock(Catalog.class);
    ProductView slimItem = new ProductView(
      1L,
      1L,
      "chatgpt-plus",
      "ChatGPT Plus",
      "官方订阅",
      "GP",
      "https://cdn.example.com/cover.png",
      "10 分钟内交付",
      "",
      Source.SUPPLIER,
      Pricing.COST_PLUS,
      Delivery.API,
      Status.PUBLISHED,
      List.of(new Sku("月卡", new BigDecimal("149.00"), 10)),
      List.of(),
      false,
      true,
      List.of(new Attribute("适用品牌", "ChatGPT / OpenAI")),
      List.of(),
      Instant.parse("2026-01-01T00:00:00Z"),
      true,
      null,
      10,
      FulfillmentTag.RECHARGE,
      "chatgpt-plus",
      "ChatGPT Plus",
      "官方直充",
      false,
      1,
      new BigDecimal("149.00"),
      new BigDecimal("149.00"),
      List.of(),
      List.of()
    );
    ProductView fullItem = new ProductView(
      1L,
      1L,
      "chatgpt-plus",
      "ChatGPT Plus",
      "官方订阅",
      "GP",
      "https://cdn.example.com/cover.png",
      "10 分钟内交付",
      "完整商品说明",
      Source.SUPPLIER,
      Pricing.COST_PLUS,
      Delivery.API,
      Status.PUBLISHED,
      List.of(new Sku("月卡", new BigDecimal("149.00"), 10)),
      List.of("https://cdn.example.com/gallery-1.png"),
      false,
      true,
      List.of(new Attribute("适用品牌", "ChatGPT / OpenAI")),
      List.of(new FormField("account", "账号", "text", "邮箱", true, List.of())),
      Instant.parse("2026-01-01T00:00:00Z"),
      true,
      null,
      10,
      FulfillmentTag.RECHARGE,
      "chatgpt-plus",
      "ChatGPT Plus",
      "官方直充",
      false,
      1,
      new BigDecimal("149.00"),
      new BigDecimal("149.00"),
      List.of(),
      List.of()
    );
    Category cat = new Category(1L, "OpenAI", "openai", 10, "AI");
    when(
      catalog.list(
        anyBoolean(),
        anyString(),
        anyBoolean(),
        anyString(),
        anyString(),
        any(),
        any(),
        anyBoolean(),
        anyBoolean(),
        anyBoolean(),
        any(),
        anyInt(),
        anyInt()
      )
    ).thenReturn(new Page(List.of(slimItem), 1L, 1, 20));
    when(catalog.one(eq("chatgpt-plus"), anyString(), anyBoolean())).thenReturn(fullItem);
    when(catalog.shelves(anyString(), any(), anyBoolean())).thenReturn(
      new ShelvesResponse(1L, 1L, List.of(new Shelf(cat, 1L, 1L, List.of(slimItem))))
    );
    return catalog;
  }

  @Bean
  CatalogMapper testCatalogMapper() {
    CatalogMapper db = mock(CatalogMapper.class);
    when(db.site()).thenReturn(
      new Site("Han_B1ng Shop", "公告", "https://t.me/HAN_B1NG", "https://shop.hanb1ng.com", "wx", "a@example.com")
    );
    when(db.categories()).thenReturn(List.of(new Category(1L, "OpenAI", "openai", 10, "AI")));
    return db;
  }

  @Bean
  CatalogCache testCatalogCache() {
    return new CatalogCache(0);
  }
}

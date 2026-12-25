package com.hanb1ng.shop.product;

import static com.hanb1ng.shop.product.CatalogMapper.*;
import static com.hanb1ng.shop.product.Models.*;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.hanb1ng.shop.supplier.SupplierAdapter;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class PublicCatalogSlimTest {

  private CatalogMapper db;
  private SupplierAdapter supplier;
  private Catalog catalog;
  private Row sampleRow;
  private SkuRow sampleSku;
  private ImageRow sampleImage;

  @BeforeEach
  void setUp() {
    db = mock(CatalogMapper.class);
    supplier = mock(SupplierAdapter.class);
    when(supplier.available(anyLong())).thenReturn(true);
    catalog = new Catalog(db, supplier, new ObjectMapper(), new CatalogCache(0));

    String extraConfig = """
      {
        "attributes": [
          {"label": "适用品牌", "value": "ChatGPT / OpenAI"},
          {"label": "规格周期", "value": "月卡 / 30 天"}
        ],
        "formFields": [
          {"key": "account", "label": "充值账号", "type": "text", "placeholder": "请输入邮箱", "required": true, "options": []}
        ]
      }
      """;
    sampleRow = new Row(
      101L,
      1L,
      "chatgpt-plus",
      "ChatGPT Plus 月卡",
      "官方订阅直充",
      "GP",
      "https://cdn.example.com/cover.png",
      "10 分钟内交付",
      "这是一段很长的商品详细说明文字，包含使用教程、售后条款与注意事项……".repeat(20),
      extraConfig,
      Source.SUPPLIER,
      Pricing.COST_PLUS,
      Delivery.API,
      Status.PUBLISHED,
      true,
      10,
      FulfillmentTag.RECHARGE,
      "chatgpt-plus",
      "ChatGPT Plus",
      "官方直充",
      false,
      Instant.parse("2026-01-01T00:00:00Z"),
      false
    );
    sampleSku = new SkuRow(101L, "月卡 30 天", new BigDecimal("149.00"), 10);
    sampleImage = new ImageRow(101L, "https://cdn.example.com/gallery-1.png");
  }

  @Test
  void publicListSlimsHeavyFieldsWhilePreservingCardFields() {
    when(db.list(any())).thenReturn(List.of(sampleRow));
    when(db.count(any())).thenReturn(1L);
    when(db.skus(List.of(101L), false)).thenReturn(List.of(sampleSku));

    Page page = catalog.list(false, "", false, "", "", null, null, false, false, false, Sort.priority, 1, 20);

    assertThat(page.total()).isEqualTo(1L);
    assertThat(page.items()).hasSize(1);
    ProductView item = page.items().getFirst();
    assertThat(item.description()).isEmpty();
    assertThat(item.formFields()).isEmpty();
    assertThat(item.images()).isEmpty();
    // Card-required fields must be preserved
    assertThat(item.title()).isEqualTo("ChatGPT Plus 月卡");
    assertThat(item.summary()).isEqualTo("官方订阅直充");
    assertThat(item.coverImage()).isEqualTo("https://cdn.example.com/cover.png");
    assertThat(item.deliveryNote()).isEqualTo("10 分钟内交付");
    assertThat(item.skus()).hasSize(1);
    assertThat(item.attributes()).hasSize(2);
    verify(db, never()).images(anyList());
  }

  @Test
  void publicShelvesSlimsHeavyFields() {
    when(db.categories()).thenReturn(List.of(new Category(1L, "OpenAI", "openai", 10, "AI")));
    when(db.listAll(any())).thenReturn(List.of(sampleRow));
    when(db.skus(List.of(101L), false)).thenReturn(List.of(sampleSku));

    ShelvesResponse shelves = catalog.shelves("", null, true);

    assertThat(shelves.shelves()).hasSize(1);
    ProductView item = shelves.shelves().getFirst().items().getFirst();
    assertThat(item.description()).isEmpty();
    assertThat(item.formFields()).isEmpty();
    assertThat(item.images()).isEmpty();
    assertThat(item.attributes()).hasSize(2);
    assertThat(item.skus()).hasSize(1);
    verify(db, never()).images(anyList());
  }

  @Test
  void publicDetailReturnsFullDescriptionImagesAndFormFields() {
    when(db.find("chatgpt-plus", "", false)).thenReturn(sampleRow);
    when(db.findSiblings("chatgpt-plus", "")).thenReturn(List.of(sampleRow));
    when(db.skus(List.of(101L), false)).thenReturn(List.of(sampleSku));
    when(db.images(List.of(101L))).thenReturn(List.of(sampleImage));

    ProductView detail = catalog.one("chatgpt-plus", "", false);

    assertThat(detail.description()).contains("这是一段很长的商品详细说明文字");
    assertThat(detail.formFields()).hasSize(1);
    assertThat(detail.formFields().getFirst().key()).isEqualTo("account");
    assertThat(detail.images()).containsExactly("https://cdn.example.com/gallery-1.png");
    assertThat(detail.attributes()).hasSize(2);
  }

  @Test
  void adminListKeepsFullPayloadForEditing() {
    when(db.list(any())).thenReturn(List.of(sampleRow));
    when(db.count(any())).thenReturn(1L);
    when(db.skus(List.of(101L), true)).thenReturn(List.of(sampleSku));
    when(db.images(List.of(101L))).thenReturn(List.of(sampleImage));

    Page page = catalog.list(true, "", false, "", "", null, null, false, false, false, Sort.priority, 1, 20);

    ProductView item = page.items().getFirst();
    assertThat(item.description()).contains("这是一段很长的商品详细说明文字");
    assertThat(item.formFields()).hasSize(1);
    assertThat(item.images()).containsExactly("https://cdn.example.com/gallery-1.png");
  }
}

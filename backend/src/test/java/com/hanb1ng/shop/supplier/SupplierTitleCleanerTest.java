package com.hanb1ng.shop.supplier;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.hanb1ng.shop.pricing.PricingService;
import com.hanb1ng.shop.product.CatalogCache;
import com.hanb1ng.shop.product.ProductTaxonomyClassifier;
import com.hanb1ng.shop.supplier.HongyuClient.HongyuCommodity;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.Test;

class SupplierTitleCleanerTest {

  private static final List<String> TEN_REAL_SAMPLES = List.of(
    "Gemini ulrta  5x/20x官方代开通",
    "反重力 ulrta 企业team版 5x 额度（包反重力首登）",
    "以迭代 | 超高权重谷歌邮箱 【适合个人长期使用 | 嫌贵的话买👇工作室注册版】",
    "可能跳接码需自行解决--GPT Plus 一个月成品账号【质保全程订阅和封号】",
    "超级低价--GPT Plus 一个月成品账号【质保全程订阅和封号】",
    "Claude pro【官方直充｜月卡｜风控变低，但请看清楚商品介绍】",
    "Claude MAX5x/20x IOS 渠道官方订阅到你账号【 cdk自动充值】",
    "GPT GO 官方直充月卡【真实付费开通！保证正规充值】",
    "谷歌长效接码（选对100% 来码，无售后）",
    "谷歌过了反重力接码和提出rt的普邮【100%通过，不用再扫码，包二扫，三扫（仅下单30 分钟内）】"
  );

  @Test
  void cleansAllTenRealDirtySupplierTitlesAndPreservesMeaningfulNotes() {
    var s1 = SupplierTitleCleaner.clean(TEN_REAL_SAMPLES.get(0));
    assertThat(s1.title()).isEqualTo("Gemini Ultra 5x/20x 官方代开通");
    assertThat(s1.note()).isEmpty();

    var s2 = SupplierTitleCleaner.clean(TEN_REAL_SAMPLES.get(1));
    assertThat(s2.title()).isEqualTo("反重力 Ultra 企业 Team 版 5x 额度");
    assertThat(s2.note()).isEqualTo("包反重力首登");

    var s3 = SupplierTitleCleaner.clean(TEN_REAL_SAMPLES.get(2));
    assertThat(s3.title()).isEqualTo("超高权重谷歌邮箱");
    assertThat(s3.note()).isEqualTo("适合个人长期使用");
    assertThat(s3.title() + s3.note()).doesNotContain("以迭代", "嫌贵", "👇");

    var s4 = SupplierTitleCleaner.clean(TEN_REAL_SAMPLES.get(3));
    assertThat(s4.title()).isEqualTo("GPT Plus 成品账号 · 月卡");
    assertThat(s4.note()).contains("可能跳接码需自行解决").contains("质保全程订阅和封号");

    var s5 = SupplierTitleCleaner.clean(TEN_REAL_SAMPLES.get(4));
    assertThat(s5.title()).isEqualTo("GPT Plus 成品账号 · 月卡（特惠版）");
    assertThat(s5.note()).isEqualTo("质保全程订阅和封号");
    assertThat(s5.title()).isNotEqualTo(s4.title());

    var s6 = SupplierTitleCleaner.clean(TEN_REAL_SAMPLES.get(5));
    assertThat(s6.title()).isEqualTo("Claude Pro 官方直充月卡");
    assertThat(s6.note()).isEqualTo("风控变低，但请看清楚商品介绍");

    var s7 = SupplierTitleCleaner.clean(TEN_REAL_SAMPLES.get(6));
    assertThat(s7.title()).isEqualTo("Claude Max 5x/20x 官方直充（iOS 渠道）");
    assertThat(s7.note()).isEqualTo("CDK 自动充值");

    var s8 = SupplierTitleCleaner.clean(TEN_REAL_SAMPLES.get(7));
    assertThat(s8.title()).isEqualTo("GPT GO 官方直充月卡");
    assertThat(s8.note()).isEmpty();

    var s9 = SupplierTitleCleaner.clean(TEN_REAL_SAMPLES.get(8));
    assertThat(s9.title()).isEqualTo("谷歌长效接码");
    assertThat(s9.note()).isEqualTo("选对 100% 来码，无售后");

    var s10 = SupplierTitleCleaner.clean(TEN_REAL_SAMPLES.get(9));
    assertThat(s10.title()).isEqualTo("谷歌普邮（已过反重力接码 / RT）");
    assertThat(s10.note()).contains("包二扫/三扫（仅下单 30 分钟内）");

    // Verify zero duplicate titles across all 10 cleaned products
    Set<String> uniqueTitles = new HashSet<>();
    for (String raw : TEN_REAL_SAMPLES) {
      String cleaned = SupplierTitleCleaner.clean(raw).title();
      assertThat(cleaned).isNotBlank();
      assertThat(uniqueTitles.add(cleaned))
        .as("Duplicate cleaned title detected: %s", cleaned)
        .isTrue();
    }
  }

  @Test
  void syncItemsRefreshesUnlockedProductTitleAndPreservesLockedProduct() {
    HongyuClient client = mock(HongyuClient.class);
    SupplierMapper db = mock(SupplierMapper.class);
    PricingService pricing = mock(PricingService.class);
    CatalogCache cache = new CatalogCache(0);
    var service = new SupplierSyncService(client, db, pricing, new ObjectMapper(), cache);

    when(db.findCategoryIdBySlug("openai")).thenReturn(1L);
    when(db.findCategoryIdBySlug("coding-ai")).thenReturn(2L);
    when(db.findCategoryIdBySlug("gemini")).thenReturn(3L);
    when(db.findCategoryIdBySlug("creative-office")).thenReturn(4L);
    when(db.findCategoryIdBySlug("accounts")).thenReturn(5L);
    when(db.findCategoryIdBySlug("services")).thenReturn(6L);

    var unlockedExisting = new SupplierMapper.SupplierProductRow(
      10L,
      "HONGYU",
      "1001",
      101L,
      "Claude pro【官方直充｜月卡｜风控变低，但请看清楚商品介绍】",
      "RECHARGE",
      new BigDecimal("140.00"),
      true,
      Instant.now(),
      "claude-1001"
    );
    var lockedExisting = new SupplierMapper.SupplierProductRow(
      11L,
      "HONGYU",
      "1002",
      102L,
      "谷歌长效接码（选对100% 来码，无售后）",
      "GOODS",
      new BigDecimal("15.00"),
      true,
      Instant.now(),
      "google-1002"
    );
    when(db.findAllBySupplier("HONGYU")).thenReturn(List.of(unlockedExisting, lockedExisting));
    when(db.lockProduct(101L)).thenReturn(101L);
    when(db.lockProduct(102L)).thenReturn(102L);
    when(db.isTaxonomyLocked(101L)).thenReturn(false);
    when(db.isTaxonomyLocked(102L)).thenReturn(true);
    when(db.countSkus(anyLong())).thenReturn(1);

    List<HongyuCommodity> feed = List.of(
      new HongyuCommodity(
        "1001",
        "Claude pro【官方直充｜月卡｜风控变低，但请看清楚商品介绍】",
        new BigDecimal("145.00"),
        null,
        "Claude",
        List.of("官方直充"),
        0,
        "有货",
        true,
        List.of()
      ),
      new HongyuCommodity(
        "1002",
        "谷歌长效接码（选对100% 来码，无售后）",
        new BigDecimal("16.00"),
        null,
        "Google",
        List.of(),
        0,
        "有货",
        true,
        List.of()
      )
    );

    var result = service.syncItems(feed);
    assertThat(result.created()).isZero();
    assertThat(result.updated()).isEqualTo(2);

    // Unlocked product gets refreshed with cleaned title, summary, deliveryNote, and preserved taxonomy
    var expectedTaxonomy = ProductTaxonomyClassifier.classify(
      "1001",
      "SUPPLIER",
      "COST_PLUS",
      feed.get(0).name(),
      SupplierSyncService.buildSummary("RECHARGE", "风控变低，但请看清楚商品介绍"),
      "官方直充"
    );
    verify(db).updateUnlockedTaxonomy(
      eq(101L),
      eq("Claude Pro 官方直充月卡"),
      contains("风控变低，但请看清楚商品介绍"),
      contains("风控变低，但请看清楚商品介绍"),
      eq(2L),
      eq(expectedTaxonomy.sortOrder()),
      eq(expectedTaxonomy.fulfillmentTag()),
      eq("claude-family"),
      eq(expectedTaxonomy.groupTitle()),
      eq(expectedTaxonomy.variantLabel())
    );

    // Locked product must NOT have its title or taxonomy overwritten
    verify(db, never()).updateUnlockedTaxonomy(
      eq(102L),
      anyString(),
      anyString(),
      anyString(),
      anyLong(),
      anyInt(),
      anyString(),
      any(),
      any(),
      any()
    );

    // Pricing reference sync runs for both
    verify(pricing).syncSupplierReferencePrice(101L, new BigDecimal("145.00"));
    verify(pricing).syncSupplierReferencePrice(102L, new BigDecimal("16.00"));
  }
}

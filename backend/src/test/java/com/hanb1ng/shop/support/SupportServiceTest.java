package com.hanb1ng.shop.support;

import static com.hanb1ng.shop.support.SupportModels.*;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.hanb1ng.shop.ops.OpsNotifier;
import com.hanb1ng.shop.product.Models.*;
import com.hanb1ng.shop.product.PublicCatalogFacade;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;

class SupportServiceTest {

  SupportMapper db;
  PublicCatalogFacade catalog;
  SupportProperties props;
  SupportToolExecutor tools;
  DeepSeekAgentClient agent;
  SupportService service;
  ObjectMapper json;

  @BeforeEach
  void setUp() {
    db = mock(SupportMapper.class);
    catalog = mock(PublicCatalogFacade.class);
    props = new SupportProperties();
    props.setApiKey(""); // Mock / local fallback mode
    json = new ObjectMapper().findAndRegisterModules();
    tools = new SupportToolExecutor(catalog, db);
    agent = new DeepSeekAgentClient(props, tools, json);
    service = new SupportService(db, props, agent, catalog, json, mock(OpsNotifier.class));
  }

  @Test
  void localAssistantUsesControlledToolsAndNeverExposesDraftsOrSecrets() {
    ProductView published = new ProductView(
      1L,
      1L,
      "chatgpt-plus",
      "ChatGPT Plus 会员",
      "官方代充服务",
      null,
      null,
      "私信确认后 10 分钟内交付",
      "说明",
      Source.SUPPLIER,
      Pricing.COST_PLUS,
      Delivery.MANUAL,
      Status.PUBLISHED,
      List.of(new Sku("月付标准版", new BigDecimal("148.00"), 10)),
      List.of(),
      false,
      true,
      List.of(),
      List.of(),
      Instant.now(),
      true,
      null,
      10,
      FulfillmentTag.RECHARGE,
      "chatgpt-plus-family",
      "ChatGPT Plus / Go 会员系列",
      "Plus 官方直充 · 月卡",
      false,
      1,
      new BigDecimal("148.00"),
      new BigDecimal("148.00"),
      List.of(),
      List.of()
    );
    when(catalog.searchPublished(anyString(), anyInt())).thenReturn(List.of(published));
    when(catalog.site()).thenReturn(
      new Site("Han_B1ng Shop", "公告", "https://t.me/HAN_B1NG", "https://hanb1ng.com", "han_b1ng", "hi@hanb1ng.com")
    );
    when(db.listKb(eq(true), anyString())).thenReturn(List.of());

    var reply = agent.reply(List.of(), "帮我对比一下商品规格，怎么联系人工私信付款，我要提交代充需求", "/products", false, null);

    assertThat(reply.handoffRequested()).isTrue();
    assertThat(reply.metadata().comparisons()).hasSize(1);
    assertThat(reply.metadata().comparisons().getFirst().price()).isEqualByComparingTo("148.00");
    assertThat(reply.metadata().ticketDraft()).isNotNull();
    assertThat(reply.metadata().ticketDraft().requiresLogin()).isTrue();
    assertThat(reply.metadata().ticketDraft().createdTicketNo()).isNull();
    assertThat(reply.metadata().ticketDraft().ticketType()).isEqualTo(TicketType.TOPUP_REQUEST);
    assertThat(reply.metadata().handoff()).isNotNull();
    assertThat(reply.metadata().handoff().telegram()).isEqualTo("https://t.me/HAN_B1NG");
    assertThat(reply.metrics()).isNotNull();
    assertThat(reply.metrics().aiMode()).isEqualTo("LOCAL");
  }

  @Test
  void searchToolsReportUnmatchedHonestlyAndSupportTokenizedKbAndUserTicketIsolation() {
    when(catalog.searchPublished(anyString(), anyInt())).thenReturn(List.of());
    when(catalog.categories()).thenReturn(List.of());

    var productResult = tools.searchProducts("不存在的商品xyz", 4);
    assertThat(productResult.matched()).isFalse();
    assertThat(productResult.products()).isEmpty();

    var customProduct = new ProductView(
      2L,
      1L,
      "custom-agent",
      "私有 Agent 定制开发",
      "按需定制",
      null,
      null,
      "沟通排期",
      "说明",
      Source.SELF,
      Pricing.CUSTOM,
      Delivery.MANUAL,
      Status.PUBLISHED,
      List.of(),
      List.of(),
      false,
      true,
      List.of(),
      List.of(),
      Instant.now(),
      true,
      null,
      10,
      FulfillmentTag.CUSTOM,
      null,
      null,
      null,
      false,
      1,
      null,
      null,
      List.of(),
      List.of()
    );
    when(catalog.findPublishedBySlug("custom-agent")).thenReturn(customProduct);
    var cmp = tools.compareSkus(List.of("custom-agent"), "");
    assertThat(cmp.matched()).isTrue();
    assertThat(cmp.rows()).hasSize(1);
    assertThat(cmp.rows().getFirst().price()).isNull();

    var kb1 = new KbArticle(
      1L,
      "purchase-guide",
      "如何购买商品与私信付款",
      KbCategory.PURCHASE,
      "购买,付款,微信,Telegram",
      "私信店主确认后付款",
      true,
      10,
      Instant.now(),
      Instant.now()
    );
    when(db.listKb(true, "")).thenReturn(List.of(kb1));
    var kbMatch = tools.searchKb("微信 怎么付款");
    assertThat(kbMatch.matched()).isTrue();
    assertThat(kbMatch.articles()).hasSize(1);

    var kbMiss = tools.searchKb("完全无关的火星词");
    assertThat(kbMiss.matched()).isFalse();
    assertThat(kbMiss.articles()).isEmpty();
    assertThat(kbMiss.availableTitles()).containsExactly("如何购买商品与私信付款");

    var aliceTicket = new SupportMapper.TicketRow(
      100L,
      "RQ-20261225-ABC123",
      1L,
      "alice",
      null,
      null,
      TicketType.TOPUP_REQUEST,
      TicketStatus.IN_PROGRESS,
      TicketPriority.NORMAL,
      "代充需求",
      null,
      null,
      null,
      ContactChannel.TELEGRAM,
      "@alice",
      "详情",
      Instant.now(),
      Instant.now()
    );
    when(db.findTicket("RQ-20261225-ABC123")).thenReturn(aliceTicket);
    when(db.listReplies(100L)).thenReturn(List.of());

    var aliceLookup = tools.lookupUserTickets(1L, "RQ-20261225-ABC123");
    assertThat(aliceLookup.get("found")).isEqualTo(true);

    var bobLookup = tools.lookupUserTickets(2L, "RQ-20261225-ABC123");
    assertThat(bobLookup.get("found")).isEqualTo(false);
  }

  @Test
  void guestSessionOwnershipIsStrictlyEnforced() {
    UUID sessionNo = UUID.randomUUID();
    var row = new SupportMapper.SessionRow(
      10L,
      sessionNo,
      null,
      "abcdef0123456789abcdef0123456789",
      "在线客服咨询",
      "/products",
      false,
      Instant.now(),
      Instant.now()
    );
    when(db.findSession(sessionNo)).thenReturn(row);
    when(db.listMessages(10L)).thenReturn(List.of());

    // Wrong or missing token -> 404
    assertThatThrownBy(() -> service.getSession(sessionNo, null, null))
      .isInstanceOf(ResponseStatusException.class)
      .extracting(e -> ((ResponseStatusException) e).getStatusCode())
      .isEqualTo(HttpStatus.NOT_FOUND);

    assertThatThrownBy(() -> service.getSession(sessionNo, null, "wrong0123456789wrong0123456789"))
      .isInstanceOf(ResponseStatusException.class)
      .extracting(e -> ((ResponseStatusException) e).getStatusCode())
      .isEqualTo(HttpStatus.NOT_FOUND);

    // Matching token -> succeeds
    var detail = service.getSession(sessionNo, null, "abcdef0123456789abcdef0123456789");
    assertThat(detail.sessionNo()).isEqualTo(sessionNo);
  }

  @Test
  void ticketAccessEnforcesUserIsolation() {
    when(db.findUserId("alice")).thenReturn(1L);
    when(db.findUserId("bob")).thenReturn(2L);
    var aliceTicket = new SupportMapper.TicketRow(
      100L,
      "RQ-20261221-ABCDEF",
      1L,
      "alice",
      null,
      null,
      TicketType.TOPUP_REQUEST,
      TicketStatus.OPEN,
      TicketPriority.NORMAL,
      "代充需求",
      null,
      null,
      null,
      ContactChannel.TELEGRAM,
      "@alice",
      "详情",
      Instant.now(),
      Instant.now()
    );
    when(db.findTicket("RQ-20261221-ABCDEF")).thenReturn(aliceTicket);
    when(db.listReplies(100L)).thenReturn(List.of());

    assertThat(service.getUserTicket("alice", "RQ-20261221-ABCDEF").ticketNo()).isEqualTo("RQ-20261221-ABCDEF");
    assertThatThrownBy(() -> service.getUserTicket("bob", "RQ-20261221-ABCDEF"))
      .isInstanceOf(ResponseStatusException.class)
      .extracting(e -> ((ResponseStatusException) e).getStatusCode())
      .isEqualTo(HttpStatus.NOT_FOUND);
  }
}

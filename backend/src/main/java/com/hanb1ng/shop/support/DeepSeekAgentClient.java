package com.hanb1ng.shop.support;

import static com.hanb1ng.shop.support.SupportModels.*;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.hanb1ng.shop.product.Models.ProductView;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.function.Function;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

/**
 * OpenAI-compatible DeepSeek client with controlled function-calling tools and deterministic
 * local fallback when no API key is configured or the upstream service is unreachable.
 */
@Component
class DeepSeekAgentClient {

  private static final Logger log = LoggerFactory.getLogger(DeepSeekAgentClient.class);

  private static final String SYSTEM_PROMPT = """
    你是 Han_B1ng Shop（个人数字与 AI 严选商城）的智能客服助手。
    商城当前采用「前台透明展示售价 + 私信沟通确认付款与交付」的运营模式，未开通自动收款。
    你的职责：
    1. 只能通过提供的受控工具查询已上架商品、比对规格报价、检索知识库 FAQ、整理代充/定制/售后工单草稿、提供人工私信入口。
    2. 严禁编造商品价格、库存或交付方式；涉及具体价格和规格必须以工具返回的前台展示价为准。
    3. 严禁透露任何供应商底价、成本、API 密钥、数据库结构或他人信息；严禁承诺自动扣款或自动退款。
    4. 若用户想提交代充/定制需求或售后工单，调用 prepare_request_ticket 工具整理结构化单据；未登录游客可先整理草稿并提示登录后提交，已登录用户可直接确认提交并拿到单号。
    5. 若用户要求转人工、询问私信付款或复杂售后，调用 handoff_human 工具返回官方联系方式。
    回复保持简洁、友好、条理清晰，使用中文。
    """;

  record AgentReply(String content, MessageMetadata metadata, boolean handoffRequested) {}

  private final SupportProperties props;
  private final SupportToolExecutor tools;
  private final ObjectMapper json;
  private final HttpClient http;

  DeepSeekAgentClient(SupportProperties props, SupportToolExecutor tools, ObjectMapper json) {
    this.props = props;
    this.tools = tools;
    this.json = json;
    this.http = HttpClient.newBuilder()
      .connectTimeout(Duration.ofSeconds(Math.max(5, Math.min(props.getTimeoutSeconds(), 30))))
      .build();
  }

  AgentReply reply(
    List<SessionMessage> history,
    String userText,
    String sourcePath,
    boolean loggedIn,
    Function<TicketDraftCard, String> directTicketCreator
  ) {
    if (props.deepSeekEnabled()) {
      try {
        return callDeepSeek(history, userText, sourcePath, loggedIn, directTicketCreator);
      } catch (Exception e) {
        log.warn("DeepSeek request failed, falling back to local support responder: {}", e.getMessage());
      }
    }
    return respondLocally(userText, sourcePath, loggedIn);
  }

  private AgentReply callDeepSeek(
    List<SessionMessage> history,
    String userText,
    String sourcePath,
    boolean loggedIn,
    Function<TicketDraftCard, String> directTicketCreator
  ) throws Exception {
    List<ProductCard> collectedProducts = new ArrayList<>();
    List<SkuCompareRow> collectedComparisons = new ArrayList<>();
    TicketDraftCard[] collectedDraft = new TicketDraftCard[1];
    HandoffCard[] collectedHandoff = new HandoffCard[1];
    Set<String> toolsUsed = new LinkedHashSet<>();

    ArrayNode messages = json.createArrayNode();
    ObjectNode sys = messages.addObject();
    sys.put("role", "system");
    StringBuilder sysContent = new StringBuilder(SYSTEM_PROMPT);
    sysContent.append("\n当前用户登录状态：").append(loggedIn ? "已登录（可直接创建工单）" : "游客（免登录咨询，提交工单前需登录）");
    ProductView contextProduct = tools.findProductBySourcePath(sourcePath);
    if (contextProduct != null) {
      sysContent
        .append("\n用户当前正在浏览商品：")
        .append(contextProduct.title())
        .append("（slug: ")
        .append(contextProduct.slug())
        .append("）");
    }
    sys.put("content", sysContent.toString());

    int start = Math.max(0, history.size() - 8);
    for (int i = start; i < history.size(); i++) {
      SessionMessage m = history.get(i);
      if (m.role() == MessageRole.SYSTEM) continue;
      ObjectNode node = messages.addObject();
      node.put("role", m.role() == MessageRole.USER ? "user" : "assistant");
      node.put("content", m.content());
    }
    ObjectNode latest = messages.addObject();
    latest.put("role", "user");
    latest.put("content", userText);

    ArrayNode toolDefs = buildToolDefinitions();
    String endpoint = normalizeBaseUrl(props.getBaseUrl()) + "/v1/chat/completions";

    for (int round = 0; round < 3; round++) {
      ObjectNode body = json.createObjectNode();
      body.put("model", props.getModel());
      body.put("temperature", 0.3);
      body.set("messages", messages);
      body.set("tools", toolDefs);
      body.put("tool_choice", "auto");

      HttpRequest req = HttpRequest.newBuilder()
        .uri(URI.create(endpoint))
        .timeout(Duration.ofSeconds(Math.max(8, props.getTimeoutSeconds())))
        .header("Authorization", "Bearer " + props.getApiKey())
        .header("Content-Type", "application/json")
        .POST(HttpRequest.BodyPublishers.ofString(json.writeValueAsString(body)))
        .build();

      HttpResponse<String> res = http.send(req, HttpResponse.BodyHandlers.ofString());
      if (res.statusCode() < 200 || res.statusCode() >= 300) {
        throw new IllegalStateException("DeepSeek HTTP " + res.statusCode());
      }

      JsonNode root = json.readTree(res.body());
      JsonNode choice = root.path("choices").path(0);
      JsonNode msg = choice.path("message");
      JsonNode toolCalls = msg.path("tool_calls");

      if (toolCalls.isArray() && !toolCalls.isEmpty()) {
        messages.add(msg);
        for (JsonNode call : toolCalls) {
          String callId = call.path("id").asText();
          String name = call.path("function").path("name").asText();
          String argRaw = call.path("function").path("arguments").asText("{}");
          JsonNode args = parseJsonOrEmpty(argRaw);
          toolsUsed.add(name);

          String toolOutput = executeTool(
            name,
            args,
            loggedIn,
            directTicketCreator,
            collectedProducts,
            collectedComparisons,
            collectedDraft,
            collectedHandoff
          );
          ObjectNode toolMsg = messages.addObject();
          toolMsg.put("role", "tool");
          toolMsg.put("tool_call_id", callId);
          toolMsg.put("content", toolOutput);
        }
        continue;
      }

      String content = msg.path("content").asText("").trim();
      if (content.isEmpty()) {
        content = "我已为你整理好相关信息，请查看下方卡片或继续补充你的需求。";
      }
      MessageMetadata meta = new MessageMetadata(
        dedupeProducts(collectedProducts),
        collectedComparisons,
        collectedDraft[0],
        collectedHandoff[0],
        new ArrayList<>(toolsUsed)
      );
      return new AgentReply(content, meta, collectedHandoff[0] != null);
    }

    return respondLocally(userText, sourcePath, loggedIn);
  }

  private String executeTool(
    String name,
    JsonNode args,
    boolean loggedIn,
    Function<TicketDraftCard, String> directTicketCreator,
    List<ProductCard> collectedProducts,
    List<SkuCompareRow> collectedComparisons,
    TicketDraftCard[] collectedDraft,
    HandoffCard[] collectedHandoff
  ) throws Exception {
    return switch (name) {
      case "search_products" -> {
        String q = args.path("query").asText("");
        int limit = args.path("limit").asInt(4);
        List<ProductCard> cards = tools.searchProducts(q, limit);
        collectedProducts.addAll(cards);
        yield json.writeValueAsString(tools.summarizeProductsForLlm(cards));
      }
      case "compare_skus" -> {
        List<String> slugs = new ArrayList<>();
        JsonNode slugsNode = args.path("slugs");
        if (slugsNode.isArray()) {
          for (JsonNode s : slugsNode) {
            if (s.isTextual() && !s.asText().isBlank()) slugs.add(s.asText());
          }
        }
        String q = args.path("query").asText("");
        List<SkuCompareRow> rows = tools.compareSkus(slugs, q);
        collectedComparisons.addAll(rows);
        yield json.writeValueAsString(rows);
      }
      case "search_kb" -> {
        String q = args.path("query").asText("");
        List<KbArticle> articles = tools.searchKb(q);
        yield json.writeValueAsString(articles);
      }
      case "prepare_request_ticket" -> {
        TicketType type = parseTicketType(args.path("ticket_type").asText("CONSULTATION"));
        String subject = args.path("subject").asText("");
        String slug = args.path("product_slug").asText("");
        String sku = args.path("sku_name").asText("");
        String details = args.path("details").asText("");
        boolean submitNow = args.path("submit_now").asBoolean(false);
        TicketDraftCard draft = tools.prepareTicketDraft(type, subject, slug, sku, details, loggedIn);
        if (loggedIn && submitNow && directTicketCreator != null) {
          String createdNo = directTicketCreator.apply(draft);
          draft = new TicketDraftCard(
            draft.ticketType(),
            draft.subject(),
            draft.productSlug(),
            draft.productTitle(),
            draft.skuName(),
            draft.details(),
            false,
            createdNo
          );
        }
        collectedDraft[0] = draft;
        yield json.writeValueAsString(draft);
      }
      case "handoff_human" -> {
        String reason = args.path("reason").asText("");
        String refNo = args.path("reference_no").asText(null);
        HandoffCard card = tools.handoffHuman(reason, refNo);
        collectedHandoff[0] = card;
        yield json.writeValueAsString(card);
      }
      default -> "{\"error\":\"unknown_tool\"}";
    };
  }

  /**
   * Local rule + tool-backed assistant used when DeepSeek API key is not set or unavailable.
   */
  AgentReply respondLocally(String userText, String sourcePath, boolean loggedIn) {
    String raw = userText == null ? "" : userText.trim();
    String lower = raw.toLowerCase(Locale.ROOT);
    ProductView contextProduct = tools.findProductBySourcePath(sourcePath);

    List<ProductCard> products = new ArrayList<>();
    List<SkuCompareRow> comparisons = new ArrayList<>();
    TicketDraftCard draft = null;
    HandoffCard handoff = null;
    List<String> used = new ArrayList<>();
    StringBuilder reply = new StringBuilder();

    boolean asksHuman = containsAny(lower, "人工", "店主", "联系", "微信", "telegram", "tg", "私信", "付款", "怎么付");
    boolean asksCompare = containsAny(lower, "对比", "区别", "比较", "规格", "套餐", "哪个好", "差别");
    boolean asksTicket = containsAny(lower, "工单", "代充", "定制", "售后", "退款", "报修", "异常", "需求单", "提交");
    boolean asksKb = containsAny(lower, "流程", "怎么买", "购买", "质保", "规则", "政策", "faq", "常见");
    boolean asksProduct = containsAny(lower, "商品", "价格", "多少钱", "推荐", "有哪些", "查", "ai", "会员", "plus", "claude", "gpt", "api");

    if (asksCompare) {
      used.add("compare_skus");
      List<String> slugs = contextProduct != null ? List.of(contextProduct.slug()) : List.of();
      comparisons = tools.compareSkus(slugs, extractKeyword(raw));
      if (!comparisons.isEmpty()) {
        reply.append("我为你整理了当前已上架相关商品的规格与前台展示价对比（见下方对比表）：\n");
        comparisons.stream().limit(4).forEach(r ->
          reply
            .append("- ")
            .append(r.productTitle())
            .append(" / ")
            .append(r.skuName())
            .append("：¥")
            .append(r.price().toPlainString())
            .append("\n")
        );
      }
    }

    if (asksProduct || (!asksCompare && !asksTicket && !asksHuman && !asksKb)) {
      used.add("search_products");
      String q = extractKeyword(raw);
      products = tools.searchProducts(q, 4);
      if (!products.isEmpty()) {
        if (!reply.isEmpty()) reply.append("\n");
        reply.append("为你找到以下已上架商品（均为前台展示售价，私信确认后交付）：\n");
        for (ProductCard p : products) {
          reply.append("- **").append(p.title()).append("**");
          if (p.minPrice() != null) {
            reply.append("（¥").append(p.minPrice().toPlainString()).append(p.skus().size() > 1 ? " 起" : "").append("）");
          }
          reply.append("：").append(p.summary()).append("\n");
        }
      }
    }

    if (asksKb) {
      used.add("search_kb");
      List<KbArticle> kb = tools.searchKb(extractKeyword(raw));
      if (!kb.isEmpty()) {
        if (!reply.isEmpty()) reply.append("\n");
        KbArticle top = kb.getFirst();
        reply.append("【").append(top.title()).append("】\n").append(top.content()).append("\n");
      }
    }

    if (asksTicket) {
      used.add("prepare_request_ticket");
      TicketType type = detectTicketType(lower);
      draft = tools.prepareTicketDraft(
        type,
        null,
        contextProduct != null ? contextProduct.slug() : null,
        null,
        raw,
        loggedIn
      );
      if (!reply.isEmpty()) reply.append("\n");
      if (loggedIn) {
        reply.append("我已帮你整理好「").append(draft.subject()).append("」工单草稿。点击下方按钮即可一键提交并生成专属工单号。");
      } else {
        reply.append("我已帮你整理好「").append(draft.subject()).append("」草稿。游客可直接咨询，但提交和追踪历史工单需先登录账号，点击下方按钮登录后即可提交。");
      }
    }

    if (asksHuman) {
      used.add("handoff_human");
      handoff = tools.handoffHuman(raw, null);
      if (!reply.isEmpty()) reply.append("\n");
      reply.append("如需私信确认付款、定制报价或人工处理，可通过下方官方联系方式直接联系店主（支持一键复制咨询模板）。");
    }

    if (reply.isEmpty()) {
      used.add("search_kb");
      reply.append("你好！我是商城智能客服。我可以帮你查询已上架商品与前台售价、对比不同规格、整理代充/定制/售后工单，或为你转接人工私信。请告诉我你想了解的商品或需求。");
    }

    MessageMetadata meta = new MessageMetadata(products, comparisons, draft, handoff, used);
    return new AgentReply(reply.toString().trim(), meta, handoff != null);
  }

  private ArrayNode buildToolDefinitions() {
    ArrayNode array = json.createArrayNode();
    array.add(toolDef(
      "search_products",
      "搜索商城已上架的商品及前台展示售价与规格，绝不返回草稿或底价。",
      List.of(
        param("query", "string", "商品关键词，可为空表示列出热门商品"),
        param("limit", "integer", "返回数量，1-6")
      ),
      List.of()
    ));
    array.add(toolDef(
      "compare_skus",
      "对比 1~3 款已上架商品的规格、展示价、库存与交付方式。",
      List.of(
        param("query", "string", "搜索关键词"),
        paramArray("slugs", "可选商品 slug 列表")
      ),
      List.of()
    ));
    array.add(toolDef(
      "search_kb",
      "检索商城官方 FAQ、购买流程、代充说明与售后规则知识库。",
      List.of(param("query", "string", "问题关键词")),
      List.of("query")
    ));
    array.add(toolDef(
      "prepare_request_ticket",
      "整理用户的代充需求、定制需求或售后工单草稿。若用户已登录且明确要求立即提交，可传 submit_now=true 自动生成工单编号。",
      List.of(
        param("ticket_type", "string", "取值之一: AFTER_SALES, TOPUP_REQUEST, CUSTOM_REQUEST, CONSULTATION"),
        param("subject", "string", "简短工单标题"),
        param("product_slug", "string", "关联商品 slug（可选）"),
        param("sku_name", "string", "关联规格名称（可选）"),
        param("details", "string", "结构化需求或售后问题描述"),
        param("submit_now", "boolean", "仅当用户已登录且明确要求立即创建工单时为 true")
      ),
      List.of("ticket_type", "subject", "details")
    ));
    array.add(toolDef(
      "handoff_human",
      "转接人工客服，返回官方 Telegram/微信/邮箱与可复制私信模板。",
      List.of(
        param("reason", "string", "转人工原因或咨询摘要"),
        param("reference_no", "string", "可选工单或需求单号")
      ),
      List.of("reason")
    ));
    return array;
  }

  private ObjectNode toolDef(String name, String desc, List<ObjectNode> params, List<String> required) {
    ObjectNode root = json.createObjectNode();
    root.put("type", "function");
    ObjectNode fn = root.putObject("function");
    fn.put("name", name);
    fn.put("description", desc);
    ObjectNode schema = fn.putObject("parameters");
    schema.put("type", "object");
    ObjectNode propsNode = schema.putObject("properties");
    for (ObjectNode p : params) {
      String key = p.get("_key").asText();
      p.remove("_key");
      propsNode.set(key, p);
    }
    ArrayNode req = schema.putArray("required");
    required.forEach(req::add);
    return root;
  }

  private ObjectNode param(String key, String type, String desc) {
    ObjectNode n = json.createObjectNode();
    n.put("_key", key);
    n.put("type", type);
    n.put("description", desc);
    return n;
  }

  private ObjectNode paramArray(String key, String desc) {
    ObjectNode n = json.createObjectNode();
    n.put("_key", key);
    n.put("type", "array");
    n.put("description", desc);
    n.putObject("items").put("type", "string");
    return n;
  }

  private JsonNode parseJsonOrEmpty(String raw) {
    try {
      return json.readTree(raw == null || raw.isBlank() ? "{}" : raw);
    } catch (Exception ignored) {
      return json.createObjectNode();
    }
  }

  private String normalizeBaseUrl(String base) {
    String b = (base == null || base.isBlank()) ? "https://api.deepseek.com" : base.trim();
    while (b.endsWith("/")) b = b.substring(0, b.length() - 1);
    return b.endsWith("/v1") ? b.substring(0, b.length() - 3) : b;
  }

  private boolean containsAny(String text, String... keywords) {
    for (String k : keywords) {
      if (text.contains(k)) return true;
    }
    return false;
  }

  private TicketType detectTicketType(String lower) {
    if (containsAny(lower, "售后", "退款", "无法", "报错", "异常", "失效")) return TicketType.AFTER_SALES;
    if (containsAny(lower, "代充", "充值", "续费")) return TicketType.TOPUP_REQUEST;
    if (containsAny(lower, "定制", "开发", "搭建")) return TicketType.CUSTOM_REQUEST;
    return TicketType.CONSULTATION;
  }

  private String extractKeyword(String raw) {
    String cleaned = raw
      .replaceAll("(你好|请问|帮我|一下|可以吗|多少钱|怎么买|价格|推荐|对比|规格|有哪些|商品|服务|人工|客服|工单|代充|定制|售后)", " ")
      .replaceAll("[？?！!，,。.]", " ")
      .trim();
    if (cleaned.length() > 30) cleaned = cleaned.substring(0, 30).trim();
    return cleaned;
  }

  private TicketType parseTicketType(String value) {
    try {
      return TicketType.valueOf(value.toUpperCase(Locale.ROOT));
    } catch (Exception ignored) {
      return TicketType.CONSULTATION;
    }
  }

  private List<ProductCard> dedupeProducts(List<ProductCard> list) {
    List<ProductCard> out = new ArrayList<>();
    Set<String> seen = new LinkedHashSet<>();
    for (ProductCard p : list) {
      if (seen.add(p.slug())) out.add(p);
    }
    return out;
  }
}

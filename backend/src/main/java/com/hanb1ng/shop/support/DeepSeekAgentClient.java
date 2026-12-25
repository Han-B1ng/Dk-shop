package com.hanb1ng.shop.support;

import static com.hanb1ng.shop.support.SupportModels.*;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.hanb1ng.shop.product.Models.ProductView;
import java.io.BufferedReader;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.stream.Collectors;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

/**
 * OpenAI-compatible DeepSeek client with controlled function-calling tools, SSE streaming,
 * tool-progress callbacks, metrics tracking, and deterministic local fallback.
 */
@Component
class DeepSeekAgentClient {

  private static final Logger log = LoggerFactory.getLogger(DeepSeekAgentClient.class);
  private static final int HISTORY_WINDOW = 16;
  private static final int MAX_TOOL_ROUNDS = 3;

  private static final String SYSTEM_PROMPT = """
    你是 Han_B1ng Shop（个人数字与 AI 严选商城）的智能客服与导购助手。
    商城当前采用「前台透明展示售价 + 私信沟通确认付款与交付」的运营模式，未开通自动收款。
    你的职责与原则：
    1. 只能通过受控工具查询已上架商品、商品总览、规格对比、知识库 FAQ、本人已有工单、整理工单草稿和提供人工私信入口。
    2. 严禁编造商品价格、库存或交付方式；涉及具体价格与规格必须以工具返回的前台展示价为准。如果某商品 price 为 null，说明是按需求定制报价，绝不能说成 0 元或免费。
    3. 当 search_products 返回 matched=false 时，先调用 list_catalog_overview 查看全站已上架商品目录判断是否有相近替代；若确实没有，必须诚实告知暂无对应上架商品，并可引导用户提交定制/代充需求工单。
    4. 导购推荐时，结合用户的预算、使用场景与周期，给出清晰的对比建议与取舍，不要生硬罗列。
    5. 严禁透露任何供应商底价、成本、API 密钥、数据库结构或他人信息；严禁承诺自动扣款或自动退款。
    6. 当用户想提交代充/定制需求或售后工单时，调用 prepare_request_ticket 生成结构化草稿卡片，并提示用户核对后点击下方按钮确认提交（你不会自动建单）。
    7. 已登录用户询问自己工单进度时，调用 get_my_tickets 查询本人工单状态与最新回复。
    8. 若用户要求转人工、询问私信付款或复杂售后，调用 handoff_human，并在 reason 中写清 1~2 句精炼的需求摘要（包含商品、规格/预算或核心问题），方便店主直接接手。
    回复保持简洁、友好、条理清晰，使用中文。
    """;

  interface AgentStreamListener {
    AgentStreamListener NOOP = new AgentStreamListener() {};

    default void onStatus(String step, String label) {}

    default void onDelta(String text) {}
  }

  record AgentMetrics(
    String aiMode,
    String model,
    int rounds,
    int promptTokens,
    int completionTokens,
    int totalTokens,
    int latencyMs,
    String fallbackReason
  ) {}

  record AgentReply(
    String content,
    MessageMetadata metadata,
    boolean handoffRequested,
    AgentMetrics metrics
  ) {}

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
    Long userId
  ) {
    return execute(history, userText, sourcePath, loggedIn, userId, AgentStreamListener.NOOP, false);
  }

  AgentReply streamReply(
    List<SessionMessage> history,
    String userText,
    String sourcePath,
    boolean loggedIn,
    Long userId,
    AgentStreamListener listener
  ) {
    return execute(
      history,
      userText,
      sourcePath,
      loggedIn,
      userId,
      listener == null ? AgentStreamListener.NOOP : listener,
      true
    );
  }

  private AgentReply execute(
    List<SessionMessage> history,
    String userText,
    String sourcePath,
    boolean loggedIn,
    Long userId,
    AgentStreamListener listener,
    boolean stream
  ) {
    long startNs = System.nanoTime();
    if (props.deepSeekEnabled()) {
      try {
        return callDeepSeek(history, userText, sourcePath, loggedIn, userId, listener, stream, startNs);
      } catch (Exception e) {
        String reason = e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage();
        log.warn("DeepSeek request failed, falling back to local support responder: {}", reason);
        listener.onStatus("fallback", "模型连接超时，已切换本地助手继续处理…");
        return respondLocally(userText, sourcePath, loggedIn, userId, listener, stream, startNs, "FALLBACK", trimReason(reason));
      }
    }
    return respondLocally(userText, sourcePath, loggedIn, userId, listener, stream, startNs, "LOCAL", null);
  }

  private AgentReply callDeepSeek(
    List<SessionMessage> history,
    String userText,
    String sourcePath,
    boolean loggedIn,
    Long userId,
    AgentStreamListener listener,
    boolean stream,
    long startNs
  ) throws Exception {
    List<ProductCard> collectedProducts = new ArrayList<>();
    List<SkuCompareRow> collectedComparisons = new ArrayList<>();
    TicketDraftCard[] collectedDraft = new TicketDraftCard[1];
    HandoffCard[] collectedHandoff = new HandoffCard[1];
    Set<String> toolsUsed = new LinkedHashSet<>();

    ArrayNode messages = buildInitialMessages(history, userText, sourcePath, loggedIn);
    ArrayNode toolDefs = buildToolDefinitions(loggedIn && userId != null);
    String endpoint = normalizeBaseUrl(props.getBaseUrl()) + "/v1/chat/completions";

    int promptTokens = 0;
    int completionTokens = 0;
    int totalTokens = 0;
    int rounds = 0;

    // Allow MAX_TOOL_ROUNDS tool rounds + 1 final synthesis round with tools disabled.
    for (int round = 0; round <= MAX_TOOL_ROUNDS; round++) {
      rounds = round + 1;
      boolean allowTools = round < MAX_TOOL_ROUNDS;
      if (round == 0) {
        listener.onStatus("thinking", "正在理解你的需求…");
      } else if (!allowTools) {
        listener.onStatus("synthesizing", "正在整合查询结果并生成回复…");
      }

      ObjectNode body = json.createObjectNode();
      body.put("model", props.getModel());
      body.put("temperature", 0.3);
      body.set("messages", messages);
      if (allowTools) {
        body.set("tools", toolDefs);
        body.put("tool_choice", "auto");
      }
      if (stream) {
        body.put("stream", true);
        body.putObject("stream_options").put("include_usage", true);
      }

      HttpRequest req = HttpRequest.newBuilder()
        .uri(URI.create(endpoint))
        .timeout(Duration.ofSeconds(Math.max(10, props.getTimeoutSeconds())))
        .header("Authorization", "Bearer " + props.getApiKey())
        .header("Content-Type", "application/json")
        .POST(HttpRequest.BodyPublishers.ofString(json.writeValueAsString(body)))
        .build();

      RoundResult roundResult = stream
        ? readStreamingRound(req, listener)
        : readBlockingRound(req);

      promptTokens += roundResult.promptTokens();
      completionTokens += roundResult.completionTokens();
      totalTokens += roundResult.totalTokens();

      if (allowTools && !roundResult.toolCalls().isEmpty()) {
        ObjectNode assistantMsg = messages.addObject();
        assistantMsg.put("role", "assistant");
        if (roundResult.content().isBlank()) {
          assistantMsg.putNull("content");
        } else {
          assistantMsg.put("content", roundResult.content());
        }
        ArrayNode callsNode = assistantMsg.putArray("tool_calls");
        for (ToolCallSpec call : roundResult.toolCalls()) {
          ObjectNode cn = callsNode.addObject();
          cn.put("id", call.id());
          cn.put("type", "function");
          ObjectNode fn = cn.putObject("function");
          fn.put("name", call.name());
          fn.put("arguments", call.arguments());
        }

        for (ToolCallSpec call : roundResult.toolCalls()) {
          JsonNode args = parseJsonOrEmpty(call.arguments());
          toolsUsed.add(call.name());
          listener.onStatus(call.name(), toolStatusLabel(call.name()));

          String toolOutput = executeTool(
            call.name(),
            args,
            loggedIn,
            userId,
            collectedProducts,
            collectedComparisons,
            collectedDraft,
            collectedHandoff
          );
          ObjectNode toolMsg = messages.addObject();
          toolMsg.put("role", "tool");
          toolMsg.put("tool_call_id", call.id());
          toolMsg.put("content", toolOutput);
        }
        continue;
      }

      String content = roundResult.content().trim();
      if (content.isEmpty()) {
        content = "我已为你整理好相关信息，请查看下方卡片或继续补充你的需求。";
        if (stream) listener.onDelta(content);
      }

      MessageMetadata meta = new MessageMetadata(
        dedupeProducts(collectedProducts),
        collectedComparisons,
        collectedDraft[0],
        collectedHandoff[0],
        new ArrayList<>(toolsUsed)
      );
      int latencyMs = elapsedMs(startNs);
      AgentMetrics metrics = new AgentMetrics(
        "DEEPSEEK",
        props.getModel(),
        rounds,
        promptTokens,
        completionTokens,
        totalTokens > 0 ? totalTokens : (promptTokens + completionTokens),
        latencyMs,
        null
      );
      return new AgentReply(content, meta, collectedHandoff[0] != null, metrics);
    }

    // Should be unreachable due to the final no-tools round, but keep a safe guard.
    return respondLocally(userText, sourcePath, loggedIn, userId, listener, stream, startNs, "FALLBACK", "max_rounds_exceeded");
  }

  private record ToolCallSpec(String id, String name, String arguments) {}

  private record RoundResult(
    String content,
    List<ToolCallSpec> toolCalls,
    int promptTokens,
    int completionTokens,
    int totalTokens
  ) {}

  private RoundResult readBlockingRound(HttpRequest req) throws Exception {
    HttpResponse<String> res = http.send(req, HttpResponse.BodyHandlers.ofString());
    if (res.statusCode() < 200 || res.statusCode() >= 300) {
      throw new IllegalStateException("DeepSeek HTTP " + res.statusCode());
    }
    JsonNode root = json.readTree(res.body());
    JsonNode msg = root.path("choices").path(0).path("message");
    String content = msg.path("content").asText("");
    List<ToolCallSpec> calls = new ArrayList<>();
    JsonNode toolCallsNode = msg.path("tool_calls");
    if (toolCallsNode.isArray()) {
      for (JsonNode c : toolCallsNode) {
        calls.add(new ToolCallSpec(
          c.path("id").asText(""),
          c.path("function").path("name").asText(""),
          c.path("function").path("arguments").asText("{}")
        ));
      }
    }
    JsonNode usage = root.path("usage");
    return new RoundResult(
      content,
      calls,
      usage.path("prompt_tokens").asInt(0),
      usage.path("completion_tokens").asInt(0),
      usage.path("total_tokens").asInt(0)
    );
  }

  private RoundResult readStreamingRound(HttpRequest req, AgentStreamListener listener) throws Exception {
    HttpResponse<InputStream> res = http.send(req, HttpResponse.BodyHandlers.ofInputStream());
    if (res.statusCode() < 200 || res.statusCode() >= 300) {
      try (InputStream body = res.body()) {
        body.readNBytes(512);
      }
      throw new IllegalStateException("DeepSeek HTTP " + res.statusCode());
    }

    StringBuilder content = new StringBuilder();
    Map<Integer, StringBuilder> callIds = new TreeMap<>();
    Map<Integer, StringBuilder> callNames = new TreeMap<>();
    Map<Integer, StringBuilder> callArgs = new TreeMap<>();
    int promptTokens = 0;
    int completionTokens = 0;
    int totalTokens = 0;

    try (BufferedReader reader = new BufferedReader(new InputStreamReader(res.body(), StandardCharsets.UTF_8))) {
      String line;
      while ((line = reader.readLine()) != null) {
        if (!line.startsWith("data:")) continue;
        String payload = line.substring(5).trim();
        if (payload.isEmpty() || "[DONE]".equals(payload)) continue;

        JsonNode chunk;
        try {
          chunk = json.readTree(payload);
        } catch (Exception ignored) {
          continue;
        }

        JsonNode usage = chunk.path("usage");
        if (usage.isObject()) {
          promptTokens = usage.path("prompt_tokens").asInt(promptTokens);
          completionTokens = usage.path("completion_tokens").asInt(completionTokens);
          totalTokens = usage.path("total_tokens").asInt(totalTokens);
        }

        JsonNode delta = chunk.path("choices").path(0).path("delta");
        if (delta.isMissingNode() || delta.isNull()) continue;

        JsonNode textNode = delta.path("content");
        if (textNode.isTextual() && !textNode.asText().isEmpty()) {
          String piece = textNode.asText();
          content.append(piece);
          listener.onDelta(piece);
        }

        JsonNode tcArray = delta.path("tool_calls");
        if (tcArray.isArray()) {
          for (JsonNode tc : tcArray) {
            int idx = tc.path("index").asInt(0);
            String idPart = tc.path("id").asText("");
            if (!idPart.isEmpty()) {
              callIds.computeIfAbsent(idx, k -> new StringBuilder()).append(idPart);
            }
            JsonNode fn = tc.path("function");
            String namePart = fn.path("name").asText("");
            if (!namePart.isEmpty()) {
              callNames.computeIfAbsent(idx, k -> new StringBuilder()).append(namePart);
            }
            String argPart = fn.path("arguments").asText("");
            if (!argPart.isEmpty()) {
              callArgs.computeIfAbsent(idx, k -> new StringBuilder()).append(argPart);
            }
          }
        }
      }
    }

    List<ToolCallSpec> calls = new ArrayList<>();
    for (Integer idx : callNames.keySet()) {
      String id = callIds.getOrDefault(idx, new StringBuilder("call_" + idx)).toString();
      String name = callNames.get(idx).toString();
      String args = callArgs.getOrDefault(idx, new StringBuilder("{}")).toString();
      if (!name.isBlank()) {
        calls.add(new ToolCallSpec(id, name, args.isBlank() ? "{}" : args));
      }
    }
    return new RoundResult(content.toString(), calls, promptTokens, completionTokens, totalTokens);
  }

  private ArrayNode buildInitialMessages(
    List<SessionMessage> history,
    String userText,
    String sourcePath,
    boolean loggedIn
  ) {
    ArrayNode messages = json.createArrayNode();
    ObjectNode sys = messages.addObject();
    sys.put("role", "system");
    StringBuilder sysContent = new StringBuilder(SYSTEM_PROMPT);
    sysContent.append("\n当前用户登录状态：").append(
      loggedIn ? "已登录（可查询本人工单进度，也可整理工单草稿由用户确认提交）" : "游客（免登录咨询，查询或提交工单前需登录）"
    );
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

    int start = Math.max(0, history.size() - HISTORY_WINDOW);
    for (int i = start; i < history.size(); i++) {
      SessionMessage m = history.get(i);
      if (m.role() == MessageRole.SYSTEM) continue;
      ObjectNode node = messages.addObject();
      node.put("role", m.role() == MessageRole.USER ? "user" : "assistant");
      String text = m.content();
      if (m.role() == MessageRole.ASSISTANT && m.metadata() != null) {
        String metaSummary = summarizeMetadataForContext(m.metadata());
        if (!metaSummary.isEmpty()) {
          text = text + "\n" + metaSummary;
        }
      }
      node.put("content", text);
    }

    ObjectNode latest = messages.addObject();
    latest.put("role", "user");
    latest.put("content", userText);
    return messages;
  }

  private String summarizeMetadataForContext(MessageMetadata meta) {
    List<String> parts = new ArrayList<>();
    if (meta.products() != null && !meta.products().isEmpty()) {
      String list = meta.products()
        .stream()
        .limit(4)
        .map(p -> p.slug() + "(" + p.title() + ")")
        .collect(Collectors.joining(", "));
      parts.add("已展示商品: " + list);
    }
    if (meta.comparisons() != null && !meta.comparisons().isEmpty()) {
      String list = meta.comparisons()
        .stream()
        .map(SkuCompareRow::productSlug)
        .distinct()
        .limit(3)
        .collect(Collectors.joining(", "));
      parts.add("已对比规格商品: " + list);
    }
    if (meta.ticketDraft() != null) {
      parts.add("已生成工单草稿: " + meta.ticketDraft().subject());
    }
    if (parts.isEmpty()) return "";
    return "[上轮卡片上下文: " + String.join("；", parts) + "]";
  }

  private String executeTool(
    String name,
    JsonNode args,
    boolean loggedIn,
    Long userId,
    List<ProductCard> collectedProducts,
    List<SkuCompareRow> collectedComparisons,
    TicketDraftCard[] collectedDraft,
    HandoffCard[] collectedHandoff
  ) throws Exception {
    return switch (name) {
      case "search_products" -> {
        String q = args.path("query").asText("");
        int limit = args.path("limit").asInt(4);
        var result = tools.searchProducts(q, limit);
        if (result.matched()) {
          collectedProducts.addAll(result.products());
        }
        yield json.writeValueAsString(tools.summarizeProductsForLlm(result));
      }
      case "list_catalog_overview" -> {
        var items = tools.listCatalogOverview();
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("count", items.size());
        out.put("items", items);
        yield json.writeValueAsString(out);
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
        var result = tools.compareSkus(slugs, q);
        if (result.matched()) {
          collectedComparisons.addAll(result.rows());
        }
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("matched", result.matched());
        out.put("rows", result.rows());
        if (!result.matched()) {
          out.put("hint", "未找到可对比的已上架商品，可先调用 list_catalog_overview 获取准确 slug。");
        }
        yield json.writeValueAsString(out);
      }
      case "search_kb" -> {
        String q = args.path("query").asText("");
        var result = tools.searchKb(q);
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("matched", result.matched());
        out.put("articles", result.articles());
        if (!result.matched()) {
          out.put("availableTitles", result.availableTitles());
          out.put("hint", "知识库未直接命中该关键词，可参考 availableTitles 换关键词再查或结合已知商城规则回答。");
        }
        yield json.writeValueAsString(out);
      }
      case "get_my_tickets" -> {
        String ticketNo = args.path("ticket_no").asText("");
        yield json.writeValueAsString(tools.lookupUserTickets(loggedIn ? userId : null, ticketNo));
      }
      case "prepare_request_ticket" -> {
        TicketType type = parseTicketType(args.path("ticket_type").asText("CONSULTATION"));
        String subject = args.path("subject").asText("");
        String slug = args.path("product_slug").asText("");
        String sku = args.path("sku_name").asText("");
        String details = args.path("details").asText("");
        // Always produce an editable draft card for explicit user confirmation.
        TicketDraftCard draft = tools.prepareTicketDraft(type, subject, slug, sku, details, loggedIn);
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
  private AgentReply respondLocally(
    String userText,
    String sourcePath,
    boolean loggedIn,
    Long userId,
    AgentStreamListener listener,
    boolean stream,
    long startNs,
    String aiMode,
    String fallbackReason
  ) {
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
    boolean asksTicketProgress = containsAny(lower, "进度", "状态", "我的工单", "查工单", "单号") && !containsAny(lower, "提交", "新建");
    boolean asksTicket = containsAny(lower, "工单", "代充", "定制", "售后", "退款", "报修", "异常", "需求单", "提交") && !asksTicketProgress;
    boolean asksKb = containsAny(lower, "流程", "怎么买", "购买", "质保", "规则", "政策", "faq", "常见");
    boolean asksProduct = containsAny(lower, "商品", "价格", "多少钱", "推荐", "有哪些", "查", "ai", "会员", "plus", "claude", "gpt", "api");

    if (asksTicketProgress && loggedIn && userId != null) {
      used.add("get_my_tickets");
      listener.onStatus("get_my_tickets", toolStatusLabel("get_my_tickets"));
      Map<String, Object> ticketData = tools.lookupUserTickets(userId, "");
      @SuppressWarnings("unchecked")
      List<Map<String, Object>> list = (List<Map<String, Object>>) ticketData.getOrDefault("tickets", List.of());
      if (list.isEmpty()) {
        reply.append("你当前账号下暂无工单记录。如需提交代充、定制或售后需求，可以直接告诉我需求内容。\n");
      } else {
        reply.append("为你查询到最近的工单记录：\n");
        for (Map<String, Object> t : list) {
          reply
            .append("- **")
            .append(t.get("ticketNo"))
            .append("**（")
            .append(t.get("status"))
            .append("）：")
            .append(t.get("subject"))
            .append("\n");
        }
      }
    }

    if (asksCompare) {
      used.add("compare_skus");
      listener.onStatus("compare_skus", toolStatusLabel("compare_skus"));
      List<String> slugs = contextProduct != null ? List.of(contextProduct.slug()) : List.of();
      var cmp = tools.compareSkus(slugs, extractKeyword(raw));
      comparisons = cmp.rows();
      if (!comparisons.isEmpty()) {
        reply.append("我为你整理了当前已上架相关商品的规格与前台展示价对比（见下方对比表）：\n");
        comparisons.stream().limit(4).forEach(r ->
          reply
            .append("- ")
            .append(r.productTitle())
            .append(" / ")
            .append(r.skuName())
            .append("：")
            .append(r.price() == null ? "按需求报价" : "¥" + r.price().toPlainString())
            .append("\n")
        );
      } else {
        reply.append("暂未检索到对应关键词的已上架商品规格，你可以换个关键词或告诉我具体想了解的产品。\n");
      }
    }

    if (asksProduct || (!asksCompare && !asksTicket && !asksHuman && !asksKb && !asksTicketProgress)) {
      used.add("search_products");
      listener.onStatus("search_products", toolStatusLabel("search_products"));
      String q = extractKeyword(raw);
      var res = tools.searchProducts(q, 4);
      if (res.matched()) {
        products = res.products();
        if (!reply.isEmpty()) reply.append("\n");
        reply.append("为你找到以下已上架商品（均为前台展示售价，私信确认后交付）：\n");
        for (ProductCard p : products) {
          reply.append("- **").append(p.title()).append("**");
          if (p.minPrice() != null) {
            reply.append("（¥").append(p.minPrice().toPlainString()).append(p.skus().size() > 1 ? " 起" : "").append("）");
          }
          reply.append("：").append(p.summary()).append("\n");
        }
      } else if (!q.isBlank()) {
        if (!reply.isEmpty()) reply.append("\n");
        reply.append("暂时没有在已上架商品中找到与「").append(q).append("」直接匹配的商品。你可以告诉我你的预算或使用场景，或提交代充/定制需求工单。\n");
      }
    }

    if (asksKb) {
      used.add("search_kb");
      listener.onStatus("search_kb", toolStatusLabel("search_kb"));
      var kbRes = tools.searchKb(extractKeyword(raw));
      if (kbRes.matched() && !kbRes.articles().isEmpty()) {
        if (!reply.isEmpty()) reply.append("\n");
        KbArticle top = kbRes.articles().getFirst();
        reply.append("【").append(top.title()).append("】\n").append(top.content()).append("\n");
      }
    }

    if (asksTicket) {
      used.add("prepare_request_ticket");
      listener.onStatus("prepare_request_ticket", toolStatusLabel("prepare_request_ticket"));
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
        reply.append("我已帮你整理好「").append(draft.subject()).append("」工单草稿。请核对下方信息后点击按钮确认提交并生成专属工单号。");
      } else {
        reply.append("我已帮你整理好「").append(draft.subject()).append("」草稿。游客可直接咨询，但提交和追踪历史工单需先登录账号，点击下方按钮登录后即可确认提交。");
      }
    }

    if (asksHuman) {
      used.add("handoff_human");
      listener.onStatus("handoff_human", toolStatusLabel("handoff_human"));
      handoff = tools.handoffHuman(raw, null);
      if (!reply.isEmpty()) reply.append("\n");
      reply.append("如需私信确认付款、定制报价或人工处理，可通过下方官方联系方式直接联系店主（支持一键复制咨询模板）。");
    }

    if (reply.isEmpty()) {
      reply.append("你好！我是商城智能客服。我可以帮你查询已上架商品与前台售价、对比不同规格、整理代充/定制/售后工单、查询本人已有工单进度，或为你转接人工私信。请告诉我你想了解的商品或需求。");
    }

    String finalText = reply.toString().trim();
    if (stream) {
      listener.onDelta(finalText);
    }

    MessageMetadata meta = new MessageMetadata(products, comparisons, draft, handoff, used);
    AgentMetrics metrics = new AgentMetrics(
      aiMode,
      "local-assistant",
      1,
      0,
      0,
      0,
      elapsedMs(startNs),
      fallbackReason
    );
    return new AgentReply(finalText, meta, handoff != null, metrics);
  }

  private ArrayNode buildToolDefinitions(boolean includeUserTicketTool) {
    ArrayNode array = json.createArrayNode();
    array.add(toolDef(
      "search_products",
      "按关键词搜索商城已上架商品及前台展示售价与规格；返回 matched 标记是否命中，绝不返回草稿或底价。",
      List.of(
        param("query", "string", "商品关键词，可为空表示列出热门商品"),
        param("limit", "integer", "返回数量，1-6")
      ),
      List.of()
    ));
    array.add(toolDef(
      "list_catalog_overview",
      "获取全站已上架商品的轻量目录总览（slug、标题、定价方式、最低价），适合按场景/预算导购或在关键词搜索未命中时查找替代品。",
      List.of(),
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
    if (includeUserTicketTool) {
      array.add(toolDef(
        "get_my_tickets",
        "查询当前已登录用户本人的工单列表或指定工单号的处理进度与最新回复。",
        List.of(param("ticket_no", "string", "可选，具体工单编号（如 RQ-xxx 或 TK-xxx），留空返回最近 5 条工单")),
        List.of()
      ));
    }
    array.add(toolDef(
      "prepare_request_ticket",
      "整理用户的代充需求、定制需求或售后工单草稿卡片，供用户核对后手动确认提交。",
      List.of(
        param("ticket_type", "string", "取值之一: AFTER_SALES, TOPUP_REQUEST, CUSTOM_REQUEST, CONSULTATION"),
        param("subject", "string", "简短工单标题"),
        param("product_slug", "string", "关联商品 slug（可选）"),
        param("sku_name", "string", "关联规格名称（可选）"),
        param("details", "string", "结构化需求或售后问题描述")
      ),
      List.of("ticket_type", "subject", "details")
    ));
    array.add(toolDef(
      "handoff_human",
      "转接人工客服，返回官方 Telegram/微信/邮箱与可复制私信模板。",
      List.of(
        param("reason", "string", "1~2 句精炼的需求摘要（包含商品、规格/预算或核心问题），用于通知店主"),
        param("reference_no", "string", "可选工单或需求单号")
      ),
      List.of("reason")
    ));
    return array;
  }

  static String toolStatusLabel(String toolName) {
    return switch (toolName) {
      case "search_products" -> "正在搜索已上架商品与售价…";
      case "list_catalog_overview" -> "正在浏览商城商品目录…";
      case "compare_skus" -> "正在对比商品规格与报价…";
      case "search_kb" -> "正在检索商城帮助与规则库…";
      case "get_my_tickets" -> "正在查询你的工单进度…";
      case "prepare_request_ticket" -> "正在整理结构化工单草稿…";
      case "handoff_human" -> "正在准备人工客服与私信模板…";
      default -> "正在调用客服工具…";
    };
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

  private int elapsedMs(long startNs) {
    return (int) Math.min(Integer.MAX_VALUE, (System.nanoTime() - startNs) / 1_000_000L);
  }

  private String trimReason(String s) {
    if (s == null) return null;
    return s.length() <= 190 ? s : s.substring(0, 190);
  }
}

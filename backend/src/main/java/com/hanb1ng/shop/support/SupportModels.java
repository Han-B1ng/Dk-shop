package com.hanb1ng.shop.support;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.*;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

public class SupportModels {

  static final String SLUG = "[a-z0-9]+(-[a-z0-9]+)*";

  public enum MessageRole {
    USER,
    ASSISTANT,
    SYSTEM,
  }

  public enum KbCategory {
    FAQ,
    PURCHASE,
    AFTER_SALES,
    CUSTOM,
  }

  public enum TicketType {
    AFTER_SALES,
    TOPUP_REQUEST,
    CUSTOM_REQUEST,
    CONSULTATION,
  }

  public enum TicketStatus {
    OPEN,
    IN_PROGRESS,
    WAITING_USER,
    RESOLVED,
    CLOSED,
  }

  public enum TicketPriority {
    LOW,
    NORMAL,
    HIGH,
  }

  public enum ContactChannel {
    TELEGRAM,
    WECHAT,
    EMAIL,
    OTHER,
  }

  public enum ReplyAuthorRole {
    USER,
    ADMIN,
    SYSTEM,
  }

  @Schema(requiredProperties = { "aiMode", "model", "loggedIn" })
  public record SupportStatus(String aiMode, String model, boolean loggedIn) {}

  public record CreateSessionInput(
    @Size(max = 120) String title,
    @Size(max = 255) String sourcePath
  ) {}

  public record SendMessageInput(
    @NotBlank @Size(max = 2000) String content,
    @Size(max = 255) String sourcePath
  ) {}

  @Schema(requiredProperties = { "slug", "title", "summary", "pricingType", "deliveryType", "minPrice", "skus" })
  public record ProductCard(
    String slug,
    String title,
    String summary,
    String pricingType,
    String deliveryType,
    @Schema(nullable = true) String deliveryNote,
    @Schema(nullable = true) BigDecimal minPrice,
    List<SkuCard> skus
  ) {}

  @Schema(requiredProperties = { "name", "price", "stock" })
  public record SkuCard(String name, BigDecimal price, int stock) {}

  @Schema(requiredProperties = { "productSlug", "productTitle", "skuName", "stock", "deliveryType" })
  public record SkuCompareRow(
    String productSlug,
    String productTitle,
    String skuName,
    @Schema(nullable = true) BigDecimal price,
    int stock,
    String deliveryType,
    @Schema(nullable = true) String deliveryNote
  ) {}

  @Schema(requiredProperties = { "ticketType", "subject", "details", "requiresLogin" })
  public record TicketDraftCard(
    TicketType ticketType,
    String subject,
    @Schema(nullable = true) String productSlug,
    @Schema(nullable = true) String productTitle,
    @Schema(nullable = true) String skuName,
    String details,
    boolean requiresLogin,
    @Schema(nullable = true) String createdTicketNo
  ) {}

  @Schema(requiredProperties = { "telegram", "wechat", "email", "homepage", "suggestedText" })
  public record HandoffCard(
    String telegram,
    String wechat,
    String email,
    String homepage,
    @Schema(nullable = true) String referenceNo,
    String suggestedText
  ) {}

  @Schema(requiredProperties = { "products", "comparisons", "toolsUsed" })
  public record MessageMetadata(
    List<ProductCard> products,
    List<SkuCompareRow> comparisons,
    @Schema(nullable = true) TicketDraftCard ticketDraft,
    @Schema(nullable = true) HandoffCard handoff,
    List<String> toolsUsed
  ) {
    public MessageMetadata {
      products = products == null ? List.of() : List.copyOf(products);
      comparisons = comparisons == null ? List.of() : List.copyOf(comparisons);
      toolsUsed = toolsUsed == null ? List.of() : List.copyOf(toolsUsed);
    }

    public static MessageMetadata empty() {
      return new MessageMetadata(List.of(), List.of(), null, null, List.of());
    }
  }

  @Schema(requiredProperties = { "id", "role", "content", "metadata", "createdAt" })
  public record SessionMessage(
    long id,
    MessageRole role,
    String content,
    MessageMetadata metadata,
    Instant createdAt
  ) {}

  @Schema(requiredProperties = { "sessionNo", "title", "handoffRequested", "messageCount", "createdAt", "updatedAt" })
  public record SessionSummary(
    UUID sessionNo,
    String title,
    @Schema(nullable = true) String sourcePath,
    boolean handoffRequested,
    int messageCount,
    @Schema(nullable = true) String lastMessagePreview,
    Instant createdAt,
    Instant updatedAt
  ) {}

  @Schema(requiredProperties = { "sessionNo", "title", "handoffRequested", "messages", "createdAt", "updatedAt" })
  public record SessionDetail(
    UUID sessionNo,
    String title,
    @Schema(nullable = true) String sourcePath,
    boolean handoffRequested,
    @Schema(nullable = true) String guestToken,
    List<SessionMessage> messages,
    Instant createdAt,
    Instant updatedAt
  ) {}

  @Schema(requiredProperties = { "session", "userMessage", "assistantMessage" })
  public record SendMessageResult(
    SessionSummary session,
    SessionMessage userMessage,
    SessionMessage assistantMessage
  ) {}

  @Schema(requiredProperties = { "id", "slug", "title", "category", "keywords", "content", "published", "sortOrder", "updatedAt" })
  public record KbArticle(
    long id,
    String slug,
    String title,
    KbCategory category,
    String keywords,
    String content,
    boolean published,
    int sortOrder,
    Instant createdAt,
    Instant updatedAt
  ) {}

  public record KbArticleInput(
    @NotBlank @Pattern(regexp = SLUG) @Size(max = 120) String slug,
    @NotBlank @Size(max = 160) String title,
    @NotNull KbCategory category,
    @NotNull @Size(max = 255) String keywords,
    @NotBlank @Size(max = 8000) String content,
    boolean published,
    @Min(0) @Max(9999) int sortOrder
  ) {}

  public record CreateTicketInput(
    @NotNull TicketType ticketType,
    @NotBlank @Size(max = 160) String subject,
    @NotBlank @Size(max = 4000) String details,
    @Size(max = 120) String productSlug,
    @Size(max = 100) String skuName,
    ContactChannel contactChannel,
    @Size(max = 120) String contactValue,
    UUID sessionNo
  ) {}

  public record TicketReplyInput(
    @NotBlank @Size(max = 4000) String content,
    TicketStatus status
  ) {}

  public record UpdateTicketStatusInput(
    @NotNull TicketStatus status,
    TicketPriority priority
  ) {}

  @Schema(requiredProperties = { "id", "authorRole", "authorName", "content", "createdAt" })
  public record TicketReply(
    long id,
    ReplyAuthorRole authorRole,
    String authorName,
    String content,
    Instant createdAt
  ) {}

  @Schema(requiredProperties = { "ticketNo", "username", "ticketType", "status", "priority", "subject", "replyCount", "createdAt", "updatedAt" })
  public record TicketSummary(
    String ticketNo,
    String username,
    TicketType ticketType,
    TicketStatus status,
    TicketPriority priority,
    String subject,
    @Schema(nullable = true) String productSlug,
    @Schema(nullable = true) String productTitle,
    @Schema(nullable = true) String skuName,
    int replyCount,
    Instant createdAt,
    Instant updatedAt
  ) {}

  @Schema(requiredProperties = { "ticketNo", "username", "ticketType", "status", "priority", "subject", "details", "replies", "createdAt", "updatedAt" })
  public record TicketDetail(
    String ticketNo,
    String username,
    TicketType ticketType,
    TicketStatus status,
    TicketPriority priority,
    String subject,
    @Schema(nullable = true) String productSlug,
    @Schema(nullable = true) String productTitle,
    @Schema(nullable = true) String skuName,
    @Schema(nullable = true) ContactChannel contactChannel,
    @Schema(nullable = true) String contactValue,
    String details,
    @Schema(nullable = true) UUID sessionNo,
    List<TicketReply> replies,
    Instant createdAt,
    Instant updatedAt
  ) {}

  @Schema(requiredProperties = { "tool", "count" })
  public record ToolUsageStat(String tool, long count) {}

  @Schema(requiredProperties = { "query", "count", "lastAskedAt" })
  public record TopQueryStat(String query, long count, Instant lastAskedAt) {}

  @Schema(requiredProperties = {
    "days",
    "totalSessions",
    "handoffSessions",
    "handoffRate",
    "userMessages",
    "openTickets",
    "totalRuns",
    "deepSeekRuns",
    "fallbackRuns",
    "avgLatencyMs",
    "totalPromptTokens",
    "totalCompletionTokens",
    "totalTokens",
    "topTools",
    "recentQueries"
  })
  public record SupportAnalyticsSummary(
    int days,
    long totalSessions,
    long handoffSessions,
    double handoffRate,
    long userMessages,
    long openTickets,
    long totalRuns,
    long deepSeekRuns,
    long fallbackRuns,
    long avgLatencyMs,
    long totalPromptTokens,
    long totalCompletionTokens,
    long totalTokens,
    List<ToolUsageStat> topTools,
    List<TopQueryStat> recentQueries
  ) {}
}

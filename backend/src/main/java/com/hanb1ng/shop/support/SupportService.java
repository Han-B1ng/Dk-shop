package com.hanb1ng.shop.support;

import static com.hanb1ng.shop.support.SupportMapper.*;
import static com.hanb1ng.shop.support.SupportModels.*;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.hanb1ng.shop.ops.OpsNotifier;
import com.hanb1ng.shop.product.Models.ProductView;
import com.hanb1ng.shop.product.PublicCatalogFacade;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.util.HexFormat;
import java.util.List;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

@Service
public class SupportService {

  private static final int MAX_MESSAGES_PER_MINUTE = 12;
  private static final SecureRandom RANDOM = new SecureRandom();
  private static final HexFormat HEX = HexFormat.of();

  private final SupportMapper db;
  private final SupportProperties props;
  private final DeepSeekAgentClient agent;
  private final PublicCatalogFacade catalog;
  private final ObjectMapper json;
  private final OpsNotifier opsNotifier;

  SupportService(
    SupportMapper db,
    SupportProperties props,
    DeepSeekAgentClient agent,
    PublicCatalogFacade catalog,
    ObjectMapper json,
    OpsNotifier opsNotifier
  ) {
    this.db = db;
    this.props = props;
    this.agent = agent;
    this.catalog = catalog;
    this.json = json;
    this.opsNotifier = opsNotifier;
  }

  public SupportStatus status(String username) {
    return new SupportStatus(
      props.deepSeekEnabled() ? "DEEPSEEK" : "MOCK",
      props.deepSeekEnabled() ? props.getModel() : "local-assistant",
      username != null && !username.isBlank()
    );
  }

  // ---- Sessions ----

  @Transactional
  public SessionDetail createSession(String username, String existingGuestToken, CreateSessionInput input) {
    Long userId = resolveUserId(username);
    String guestToken = null;
    if (userId == null) {
      guestToken = isValidGuestToken(existingGuestToken) ? existingGuestToken.trim() : generateGuestToken();
    }
    String title = (input != null && input.title() != null && !input.title().isBlank())
      ? input.title().trim()
      : "在线客服咨询";
    String sourcePath = (input != null && input.sourcePath() != null && !input.sourcePath().isBlank())
      ? input.sourcePath().trim()
      : null;

    SessionRow session = db.insertSession(userId, guestToken, title, sourcePath);
    String welcome = userId != null
      ? "你好，" + username + "！我可以帮你查询商品与前台展示价、比对规格、整理并提交代充/定制/售后工单，或转接人工私信。"
      : "你好！游客可直接向我咨询商品、比对规格与了解购买流程；如需提交或追踪工单，登录后即可一键完成。";
    MessageRow greeting = db.insertMessage(session.id(), MessageRole.ASSISTANT, welcome, "{}");
    return new SessionDetail(
      session.sessionNo(),
      session.title(),
      session.sourcePath(),
      session.handoffRequested(),
      userId == null ? guestToken : null,
      List.of(toMessage(greeting)),
      session.createdAt(),
      session.updatedAt()
    );
  }

  @Transactional(readOnly = true)
  public List<SessionSummary> listSessions(String username, String guestToken) {
    Long userId = resolveUserId(username);
    if (userId != null) {
      return db.listSessionsByUser(userId).stream().map(this::toSessionSummary).toList();
    }
    if (!isValidGuestToken(guestToken)) {
      return List.of();
    }
    return db.listSessionsByGuest(guestToken.trim()).stream().map(this::toSessionSummary).toList();
  }

  @Transactional(readOnly = true)
  public SessionDetail getSession(UUID sessionNo, String username, String guestToken) {
    SessionRow session = requireOwnedSession(sessionNo, username, guestToken);
    List<SessionMessage> messages = db.listMessages(session.id()).stream().map(this::toMessage).toList();
    return new SessionDetail(
      session.sessionNo(),
      session.title(),
      session.sourcePath(),
      session.handoffRequested(),
      null,
      messages,
      session.createdAt(),
      session.updatedAt()
    );
  }

  @Transactional
  public SessionSummary claimSession(UUID sessionNo, String username, String guestToken) {
    long userId = requireUserId(username);
    if (!isValidGuestToken(guestToken)) {
      throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "缺少有效的访客会话凭证");
    }
    SessionRow session = db.findSession(sessionNo);
    if (session == null) {
      throw notFound("会话不存在");
    }
    if (session.userId() != null) {
      if (session.userId().longValue() == userId) {
        return buildSummary(session);
      }
      throw new ResponseStatusException(HttpStatus.FORBIDDEN, "无权认领该会话");
    }
    if (!constantTimeEquals(session.guestToken(), guestToken.trim())) {
      throw new ResponseStatusException(HttpStatus.FORBIDDEN, "访客会话凭证不匹配");
    }
    db.claimSession(session.id(), userId, guestToken.trim());
    return buildSummary(db.findSession(sessionNo));
  }

  @Transactional
  public SendMessageResult sendMessage(
    UUID sessionNo,
    String username,
    String guestToken,
    SendMessageInput input
  ) {
    SessionRow session = requireOwnedSession(sessionNo, username, guestToken);
    if (db.countRecentUserMessages(session.id()) >= MAX_MESSAGES_PER_MINUTE) {
      throw new ResponseStatusException(HttpStatus.TOO_MANY_REQUESTS, "提问过于频繁，请稍后再试");
    }

    String text = input.content().trim();
    List<SessionMessage> history = db.listMessages(session.id()).stream().map(this::toMessage).toList();
    MessageRow userRow = db.insertMessage(session.id(), MessageRole.USER, text, "{}");

    String effectivePath = (input.sourcePath() != null && !input.sourcePath().isBlank())
      ? input.sourcePath().trim()
      : session.sourcePath();

    boolean loggedIn = username != null && !username.isBlank();
    DeepSeekAgentClient.AgentReply reply = agent.reply(
      history,
      text,
      effectivePath,
      loggedIn,
      loggedIn
        ? draft -> createTicketFromDraft(username, session.id(), draft)
        : null
    );

    String metaJson = serializeMetadata(reply.metadata());
    MessageRow assistantRow = db.insertMessage(session.id(), MessageRole.ASSISTANT, reply.content(), metaJson);

    String nextTitle = session.title();
    if ("在线客服咨询".equals(nextTitle) || nextTitle.isBlank()) {
      nextTitle = text.length() <= 24 ? text : text.substring(0, 24) + "…";
    }
    db.touchSession(session.id(), nextTitle, effectivePath, reply.handoffRequested());
    if (!session.handoffRequested() && reply.handoffRequested()) {
      opsNotifier.notifyHumanHandoff(sessionNo, nextTitle, truncate(text, 120));
    }
    SessionRow updated = db.findSession(sessionNo);
    return new SendMessageResult(buildSummary(updated), toMessage(userRow), toMessage(assistantRow));
  }

  // ---- KB ----

  @Transactional(readOnly = true)
  public List<KbArticle> listPublicKb(String q) {
    return db.listKb(true, q == null ? "" : q.trim());
  }

  @Transactional(readOnly = true)
  public List<KbArticle> listAdminKb(String q) {
    return db.listKb(false, q == null ? "" : q.trim());
  }

  @Transactional
  public KbArticle createKb(KbArticleInput input) {
    return db.insertKb(input);
  }

  @Transactional
  public KbArticle updateKb(long id, KbArticleInput input) {
    KbArticle updated = db.updateKb(id, input);
    if (updated == null) throw notFound("知识库条目不存在");
    return updated;
  }

  @Transactional
  public void deleteKb(long id) {
    if (db.deleteKb(id) == 0) throw notFound("知识库条目不存在");
  }

  // ---- Tickets ----

  @Transactional
  public TicketDetail createTicket(String username, CreateTicketInput input) {
    long userId = requireUserId(username);
    Long sessionId = null;
    if (input.sessionNo() != null) {
      SessionRow s = db.findSession(input.sessionNo());
      if (s != null && s.userId() != null && s.userId().longValue() == userId) {
        sessionId = s.id();
      }
    }
    String productSlug = null;
    String productTitle = null;
    if (input.productSlug() != null && !input.productSlug().isBlank()) {
      ProductView p = catalog.findPublishedBySlug(input.productSlug());
      if (p != null) {
        productSlug = p.slug();
        productTitle = p.title();
      }
    }
    String ticketNo = SupportToolExecutor.generateTicketNo(input.ticketType());
    long id = db.insertTicket(
      ticketNo,
      userId,
      sessionId,
      input.ticketType(),
      input.subject().trim(),
      productSlug,
      productTitle,
      blankToNull(input.skuName()),
      input.contactChannel(),
      blankToNull(input.contactValue()),
      input.details().trim()
    );
    db.insertReply(
      id,
      ReplyAuthorRole.SYSTEM,
      "系统通知",
      "工单已创建，编号 " + ticketNo + "。如需加急处理，可通过人工私信附上此单号联系店主。"
    );
    opsNotifier.notifyNewTicket(ticketNo, input.ticketType().name(), input.subject().trim(), username);
    return toTicketDetail(db.findTicket(ticketNo));
  }

  @Transactional(readOnly = true)
  public List<TicketSummary> listUserTickets(String username, TicketStatus status) {
    long userId = requireUserId(username);
    return db.listTickets(userId, status, null, "").stream().map(this::toTicketSummary).toList();
  }

  @Transactional(readOnly = true)
  public TicketDetail getUserTicket(String username, String ticketNo) {
    long userId = requireUserId(username);
    TicketRow row = db.findTicket(ticketNo);
    if (row == null || row.userId() != userId) {
      throw notFound("工单不存在");
    }
    return toTicketDetail(row);
  }

  @Transactional
  public TicketDetail replyUserTicket(String username, String ticketNo, TicketReplyInput input) {
    long userId = requireUserId(username);
    TicketRow row = db.findTicket(ticketNo);
    if (row == null || row.userId() != userId) {
      throw notFound("工单不存在");
    }
    if (row.status() == TicketStatus.CLOSED) {
      throw new ResponseStatusException(HttpStatus.CONFLICT, "工单已关闭，如需继续咨询请新建工单");
    }
    db.insertReply(row.id(), ReplyAuthorRole.USER, username, input.content().trim());
    TicketStatus nextStatus = row.status() == TicketStatus.WAITING_USER || row.status() == TicketStatus.RESOLVED
      ? TicketStatus.IN_PROGRESS
      : row.status();
    db.updateTicketStatus(row.id(), nextStatus, null);
    return toTicketDetail(db.findTicket(ticketNo));
  }

  @Transactional
  public TicketDetail closeUserTicket(String username, String ticketNo) {
    long userId = requireUserId(username);
    TicketRow row = db.findTicket(ticketNo);
    if (row == null || row.userId() != userId) {
      throw notFound("工单不存在");
    }
    if (row.status() != TicketStatus.CLOSED) {
      db.updateTicketStatus(row.id(), TicketStatus.CLOSED, null);
      db.insertReply(row.id(), ReplyAuthorRole.SYSTEM, "系统通知", "用户已确认关闭工单。");
    }
    return toTicketDetail(db.findTicket(ticketNo));
  }

  // ---- Admin Tickets ----

  @Transactional(readOnly = true)
  public List<TicketSummary> listAdminTickets(TicketStatus status, TicketType type, String q) {
    return db
      .listTickets(null, status, type, q == null ? "" : q.trim())
      .stream()
      .map(this::toTicketSummary)
      .toList();
  }

  @Transactional(readOnly = true)
  public TicketDetail getAdminTicket(String ticketNo) {
    TicketRow row = db.findTicket(ticketNo);
    if (row == null) throw notFound("工单不存在");
    return toTicketDetail(row);
  }

  @Transactional
  public TicketDetail replyAdminTicket(String adminUsername, String ticketNo, TicketReplyInput input) {
    TicketRow row = db.findTicket(ticketNo);
    if (row == null) throw notFound("工单不存在");
    db.insertReply(row.id(), ReplyAuthorRole.ADMIN, adminUsername, input.content().trim());
    TicketStatus nextStatus = input.status() != null
      ? input.status()
      : (row.status() == TicketStatus.OPEN ? TicketStatus.WAITING_USER : row.status());
    db.updateTicketStatus(row.id(), nextStatus, null);
    return toTicketDetail(db.findTicket(ticketNo));
  }

  @Transactional
  public TicketDetail updateAdminTicketStatus(String ticketNo, UpdateTicketStatusInput input) {
    TicketRow row = db.findTicket(ticketNo);
    if (row == null) throw notFound("工单不存在");
    db.updateTicketStatus(row.id(), input.status(), input.priority());
    return toTicketDetail(db.findTicket(ticketNo));
  }

  // ---- Internal Helpers ----

  private String createTicketFromDraft(String username, long sessionId, TicketDraftCard draft) {
    long userId = requireUserId(username);
    String ticketNo = SupportToolExecutor.generateTicketNo(draft.ticketType());
    long id = db.insertTicket(
      ticketNo,
      userId,
      sessionId,
      draft.ticketType(),
      draft.subject(),
      draft.productSlug(),
      draft.productTitle(),
      draft.skuName(),
      null,
      null,
      draft.details()
    );
    db.insertReply(id, ReplyAuthorRole.SYSTEM, "系统通知", "由智能客服协助创建，编号 " + ticketNo + "。");
    opsNotifier.notifyNewTicket(ticketNo, draft.ticketType().name(), draft.subject(), username);
    return ticketNo;
  }

  private SessionRow requireOwnedSession(UUID sessionNo, String username, String guestToken) {
    SessionRow session = db.findSession(sessionNo);
    if (session == null) throw notFound("会话不存在");
    Long userId = resolveUserId(username);
    if (session.userId() != null) {
      if (userId != null && session.userId().longValue() == userId.longValue()) {
        return session;
      }
      throw notFound("会话不存在");
    }
    if (isValidGuestToken(guestToken) && constantTimeEquals(session.guestToken(), guestToken.trim())) {
      return session;
    }
    throw notFound("会话不存在");
  }

  private Long resolveUserId(String username) {
    if (username == null || username.isBlank()) return null;
    return db.findUserId(username);
  }

  private long requireUserId(String username) {
    Long id = resolveUserId(username);
    if (id == null) throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, "请先登录");
    return id;
  }

  private SessionSummary buildSummary(SessionRow s) {
    int count = db.countMessages(s.id());
    List<MessageRow> msgs = db.listMessages(s.id());
    String preview = msgs.isEmpty() ? null : truncate(msgs.getLast().content(), 80);
    return new SessionSummary(
      s.sessionNo(),
      s.title(),
      s.sourcePath(),
      s.handoffRequested(),
      count,
      preview,
      s.createdAt(),
      s.updatedAt()
    );
  }

  private SessionSummary toSessionSummary(SessionSummaryRow r) {
    return new SessionSummary(
      r.sessionNo(),
      r.title(),
      r.sourcePath(),
      r.handoffRequested(),
      r.messageCount(),
      r.lastMessagePreview(),
      r.createdAt(),
      r.updatedAt()
    );
  }

  private SessionMessage toMessage(MessageRow r) {
    return new SessionMessage(r.id(), r.role(), r.content(), parseMetadata(r.metadata()), r.createdAt());
  }

  private TicketSummary toTicketSummary(TicketSummaryRow r) {
    return new TicketSummary(
      r.ticketNo(),
      r.username(),
      r.ticketType(),
      r.status(),
      r.priority(),
      r.subject(),
      r.productSlug(),
      r.productTitle(),
      r.skuName(),
      r.replyCount(),
      r.createdAt(),
      r.updatedAt()
    );
  }

  private TicketDetail toTicketDetail(TicketRow r) {
    return new TicketDetail(
      r.ticketNo(),
      r.username(),
      r.ticketType(),
      r.status(),
      r.priority(),
      r.subject(),
      r.productSlug(),
      r.productTitle(),
      r.skuName(),
      r.contactChannel(),
      r.contactValue(),
      r.details(),
      r.sessionNo(),
      db.listReplies(r.id()),
      r.createdAt(),
      r.updatedAt()
    );
  }

  private String serializeMetadata(MessageMetadata meta) {
    try {
      return json.writeValueAsString(meta == null ? MessageMetadata.empty() : meta);
    } catch (Exception ignored) {
      return "{}";
    }
  }

  private MessageMetadata parseMetadata(String raw) {
    if (raw == null || raw.isBlank() || "{}".equals(raw.trim())) return MessageMetadata.empty();
    try {
      MessageMetadata parsed = json.readValue(raw, MessageMetadata.class);
      return parsed == null ? MessageMetadata.empty() : parsed;
    } catch (Exception ignored) {
      return MessageMetadata.empty();
    }
  }

  private static String generateGuestToken() {
    byte[] bytes = new byte[24];
    RANDOM.nextBytes(bytes);
    return HEX.formatHex(bytes);
  }

  private static boolean isValidGuestToken(String token) {
    return token != null && token.trim().length() >= 16 && token.trim().length() <= 64;
  }

  private static boolean constantTimeEquals(String a, String b) {
    if (a == null || b == null) return false;
    return MessageDigest.isEqual(a.getBytes(StandardCharsets.UTF_8), b.getBytes(StandardCharsets.UTF_8));
  }

  private static String blankToNull(String s) {
    return s == null || s.isBlank() ? null : s.trim();
  }

  private static String truncate(String s, int max) {
    if (s == null) return null;
    return s.length() <= max ? s : s.substring(0, max);
  }

  private static ResponseStatusException notFound(String msg) {
    return new ResponseStatusException(HttpStatus.NOT_FOUND, msg);
  }
}

package com.hanb1ng.shop.ops;

import static com.hanb1ng.shop.ops.OpsMapper.ServiceRequestRow;
import static com.hanb1ng.shop.ops.OpsModels.*;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

@Service
public class ServiceRequestService {

  private static final int MAX_PER_IP_PER_HOUR = 8;
  private static final String ALPHANUM = "ABCDEFGHJKLMNPQRSTUVWXYZ23456789";
  private static final DateTimeFormatter DATE_FMT = DateTimeFormatter.ofPattern("yyyyMMdd")
    .withZone(ZoneId.of("Asia/Shanghai"));
  private static final SecureRandom RANDOM = new SecureRandom();

  private final OpsMapper db;
  private final OpsNotifier notifier;
  private final Map<String, Deque<Instant>> ipRateWindows = new ConcurrentHashMap<>();

  public ServiceRequestService(OpsMapper db, OpsNotifier notifier) {
    this.db = db;
    this.notifier = notifier;
  }

  @Transactional
  public CreateServiceRequestResponse create(
    String username,
    String clientIp,
    CreateServiceRequestInput input
  ) {
    enforceIpRateLimit(clientIp);
    Long userId = resolveUserId(username);
    String requestNo = generateRequestNo();
    String serviceTitle = input.serviceTitle().trim();
    String contactInfo = input.contactInfo().trim();
    String budgetRange = blankToNull(input.budgetRange());
    String expectedTimeline = blankToNull(input.expectedTimeline());
    String productSlug = blankToNull(input.productSlug());
    String detail = input.detail().trim();

    ServiceRequestRow row = db.insertServiceRequest(
      requestNo,
      userId,
      productSlug,
      serviceTitle,
      contactInfo,
      budgetRange,
      expectedTimeline,
      detail
    );

    notifier.notifyNewServiceRequest(row.requestNo(), serviceTitle, contactInfo, budgetRange);
    return new CreateServiceRequestResponse(row.requestNo(), row.status(), row.createdAt());
  }

  @Transactional(readOnly = true)
  public PublicServiceRequestView lookup(String requestNo, String contact) {
    if (requestNo == null || requestNo.isBlank() || contact == null || contact.isBlank()) {
      throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "请提供完整的需求单号与联系方式");
    }
    ServiceRequestRow row = db.findByRequestNo(requestNo.trim().toUpperCase(Locale.ROOT));
    if (row == null) {
      throw notFound("未找到匹配的需求单，请核对单号与联系方式");
    }
    String expected = normalizeContact(row.contactInfo());
    String provided = normalizeContact(contact);
    if (!constantTimeEquals(expected, provided)) {
      throw notFound("未找到匹配的需求单，请核对单号与联系方式");
    }
    return toPublicView(row);
  }

  @Transactional(readOnly = true)
  public List<PublicServiceRequestView> listMine(String username) {
    Long userId = resolveUserId(username);
    if (userId == null) {
      throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, "请先登录");
    }
    return db.listByUser(userId).stream().map(this::toPublicView).toList();
  }

  @Transactional(readOnly = true)
  public AdminServiceRequestPage listAdmin(ServiceRequestStatus status, String q, int page, int size) {
    String query = q == null ? "" : q.trim();
    int offset = (page - 1) * size;
    long total = db.countAdminServiceRequests(status, query);
    List<AdminServiceRequestView> items = db
      .listAdminServiceRequests(status, query, size, offset)
      .stream()
      .map(this::toAdminView)
      .toList();
    return new AdminServiceRequestPage(items, total, page, size);
  }

  @Transactional
  public AdminServiceRequestView updateAdmin(long id, UpdateServiceRequestInput input) {
    ServiceRequestRow existing = db.findById(id);
    if (existing == null) {
      throw notFound("需求单不存在");
    }
    db.updateServiceRequest(
      id,
      input.status(),
      blankToNull(input.adminReply()),
      blankToNull(input.internalNote())
    );
    return toAdminView(db.findById(id));
  }

  void clearRateLimitForTests() {
    ipRateWindows.clear();
  }

  private void enforceIpRateLimit(String clientIp) {
    String key = (clientIp == null || clientIp.isBlank()) ? "unknown" : clientIp.trim();
    Instant now = Instant.now();
    Instant cutoff = now.minusSeconds(3600);
    Deque<Instant> window = ipRateWindows.computeIfAbsent(key, k -> new ArrayDeque<>());
    synchronized (window) {
      while (!window.isEmpty() && window.peekFirst().isBefore(cutoff)) {
        window.pollFirst();
      }
      if (window.size() >= MAX_PER_IP_PER_HOUR) {
        throw new ResponseStatusException(HttpStatus.TOO_MANY_REQUESTS, "提交需求过于频繁，请稍后再试");
      }
      window.addLast(now);
    }
  }

  private Long resolveUserId(String username) {
    if (username == null || username.isBlank()) return null;
    return db.findUserId(username);
  }

  private String generateRequestNo() {
    String date = DATE_FMT.format(Instant.now());
    for (int attempt = 0; attempt < 8; attempt++) {
      StringBuilder suffix = new StringBuilder(4);
      for (int i = 0; i < 4; i++) {
        suffix.append(ALPHANUM.charAt(RANDOM.nextInt(ALPHANUM.length())));
      }
      String candidate = "SR-" + date + "-" + suffix;
      if (db.findByRequestNo(candidate) == null) {
        return candidate;
      }
    }
    return "SR-" + date + "-" + UUID.randomUUID().toString().substring(0, 6).toUpperCase(Locale.ROOT);
  }

  private PublicServiceRequestView toPublicView(ServiceRequestRow r) {
    return new PublicServiceRequestView(
      r.requestNo(),
      r.productSlug(),
      r.serviceTitle(),
      maskContact(r.contactInfo()),
      r.budgetRange(),
      r.expectedTimeline(),
      r.detail(),
      r.status(),
      r.adminReply(),
      r.createdAt(),
      r.updatedAt()
    );
  }

  private AdminServiceRequestView toAdminView(ServiceRequestRow r) {
    return new AdminServiceRequestView(
      r.id(),
      r.requestNo(),
      r.userId(),
      r.username(),
      r.productSlug(),
      r.serviceTitle(),
      r.contactInfo(),
      r.budgetRange(),
      r.expectedTimeline(),
      r.detail(),
      r.status(),
      r.adminReply(),
      r.internalNote(),
      r.createdAt(),
      r.updatedAt()
    );
  }

  static String maskContact(String raw) {
    if (raw == null || raw.isBlank()) return "***";
    String s = raw.trim();
    if (s.length() <= 4) return s.charAt(0) + "***";
    return s.substring(0, 2) + "***" + s.substring(s.length() - 2);
  }

  private static String normalizeContact(String contact) {
    return contact == null ? "" : contact.trim().toLowerCase(Locale.ROOT);
  }

  private static boolean constantTimeEquals(String a, String b) {
    return MessageDigest.isEqual(a.getBytes(StandardCharsets.UTF_8), b.getBytes(StandardCharsets.UTF_8));
  }

  private static String blankToNull(String s) {
    return s == null || s.isBlank() ? null : s.trim();
  }

  private static ResponseStatusException notFound(String msg) {
    return new ResponseStatusException(HttpStatus.NOT_FOUND, msg);
  }
}

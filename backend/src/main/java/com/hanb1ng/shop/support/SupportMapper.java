package com.hanb1ng.shop.support;

import static com.hanb1ng.shop.support.SupportModels.*;

import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.apache.ibatis.annotations.*;

@Mapper
interface SupportMapper {

  record SessionRow(
    long id,
    UUID sessionNo,
    Long userId,
    String guestToken,
    String title,
    String sourcePath,
    boolean handoffRequested,
    Instant createdAt,
    Instant updatedAt
  ) {}

  record SessionSummaryRow(
    UUID sessionNo,
    String title,
    String sourcePath,
    boolean handoffRequested,
    int messageCount,
    String lastMessagePreview,
    Instant createdAt,
    Instant updatedAt
  ) {}

  record MessageRow(
    long id,
    long sessionId,
    MessageRole role,
    String content,
    String metadata,
    Instant createdAt
  ) {}

  record TicketRow(
    long id,
    String ticketNo,
    long userId,
    String username,
    Long sessionId,
    UUID sessionNo,
    TicketType ticketType,
    TicketStatus status,
    TicketPriority priority,
    String subject,
    String productSlug,
    String productTitle,
    String skuName,
    ContactChannel contactChannel,
    String contactValue,
    String details,
    Instant createdAt,
    Instant updatedAt
  ) {}

  record TicketSummaryRow(
    String ticketNo,
    String username,
    TicketType ticketType,
    TicketStatus status,
    TicketPriority priority,
    String subject,
    String productSlug,
    String productTitle,
    String skuName,
    int replyCount,
    Instant createdAt,
    Instant updatedAt
  ) {}

  record AgentRunRow(
    long id,
    String aiMode,
    String model,
    int rounds,
    int promptTokens,
    int completionTokens,
    int totalTokens,
    int latencyMs,
    String toolsUsed,
    String fallbackReason,
    String userQueryPreview,
    Instant createdAt
  ) {}

  @Select("select id from users where username = lower(#{username})")
  Long findUserId(String username);

  // ---- Sessions ----

  @Select("""
    insert into support_sessions(user_id, guest_token, title, source_path)
    values(#{userId}, #{guestToken}, #{title}, #{sourcePath})
    returning id, session_no, user_id, guest_token, title, source_path, handoff_requested, created_at, updated_at
    """)
  SessionRow insertSession(Long userId, String guestToken, String title, String sourcePath);

  @Select("""
    select id, session_no, user_id, guest_token, title, source_path, handoff_requested, created_at, updated_at
    from support_sessions
    where session_no = #{sessionNo}::uuid
    """)
  SessionRow findSession(@Param("sessionNo") UUID sessionNo);

  @Select("""
    select s.session_no, s.title, s.source_path, s.handoff_requested,
      (select count(*) from support_messages m where m.session_id = s.id) as message_count,
      (select left(m.content, 80) from support_messages m where m.session_id = s.id order by m.id desc limit 1) as last_message_preview,
      s.created_at, s.updated_at
    from support_sessions s
    where s.user_id = #{userId}
    order by s.updated_at desc, s.id desc
    limit 50
    """)
  List<SessionSummaryRow> listSessionsByUser(long userId);

  @Select("""
    select s.session_no, s.title, s.source_path, s.handoff_requested,
      (select count(*) from support_messages m where m.session_id = s.id) as message_count,
      (select left(m.content, 80) from support_messages m where m.session_id = s.id order by m.id desc limit 1) as last_message_preview,
      s.created_at, s.updated_at
    from support_sessions s
    where s.guest_token = #{guestToken} and s.user_id is null
    order by s.updated_at desc, s.id desc
    limit 30
    """)
  List<SessionSummaryRow> listSessionsByGuest(String guestToken);

  @Update("""
    update support_sessions
    set title = #{title},
        source_path = coalesce(#{sourcePath}, source_path),
        handoff_requested = handoff_requested or #{handoffRequested},
        updated_at = CURRENT_TIMESTAMP
    where id = #{id}
    """)
  void touchSession(long id, String title, String sourcePath, boolean handoffRequested);

  @Update("""
    update support_sessions
    set user_id = #{userId}, updated_at = CURRENT_TIMESTAMP
    where id = #{id} and user_id is null and guest_token = #{guestToken}
    """)
  int claimSession(long id, long userId, String guestToken);

  // ---- Messages ----

  @Select("""
    insert into support_messages(session_id, role, content, metadata)
    values(#{sessionId}, #{role}, #{content}, #{metadata}::jsonb)
    returning id, session_id, role, content, metadata::text as metadata, created_at
    """)
  MessageRow insertMessage(long sessionId, MessageRole role, String content, String metadata);

  @Select("""
    select id, session_id, role, content, metadata::text as metadata, created_at
    from support_messages
    where session_id = #{sessionId}
    order by id asc
    """)
  List<MessageRow> listMessages(long sessionId);

  @Select("select count(*) from support_messages where session_id = #{sessionId}")
  int countMessages(long sessionId);

  @Select("""
    select count(*) from support_messages
    where session_id = #{sessionId} and role = 'USER' and created_at > CURRENT_TIMESTAMP - interval '1 minute'
    """)
  int countRecentUserMessages(long sessionId);

  // ---- KB Articles ----

  @Select("""
    <script>
    select id, slug, title, category, keywords, content, published, sort_order, created_at, updated_at
    from support_kb_articles
    <where>
      <if test="publishedOnly">and published = true</if>
      <if test="q != null and q != ''">
        and (
          title ilike '%' || #{q} || '%'
          or keywords ilike '%' || #{q} || '%'
          or content ilike '%' || #{q} || '%'
        )
      </if>
    </where>
    order by sort_order asc, id asc
    </script>
    """)
  List<KbArticle> listKb(@Param("publishedOnly") boolean publishedOnly, @Param("q") String q);

  @Select("""
    select id, slug, title, category, keywords, content, published, sort_order, created_at, updated_at
    from support_kb_articles where id = #{id}
    """)
  KbArticle findKb(long id);

  @Select("""
    insert into support_kb_articles(slug, title, category, keywords, content, published, sort_order)
    values(#{slug}, #{title}, #{category}, #{keywords}, #{content}, #{published}, #{sortOrder})
    returning id, slug, title, category, keywords, content, published, sort_order, created_at, updated_at
    """)
  KbArticle insertKb(KbArticleInput input);

  @Select("""
    update support_kb_articles
    set slug = #{in.slug}, title = #{in.title}, category = #{in.category},
        keywords = #{in.keywords}, content = #{in.content},
        published = #{in.published}, sort_order = #{in.sortOrder},
        updated_at = CURRENT_TIMESTAMP
    where id = #{id}
    returning id, slug, title, category, keywords, content, published, sort_order, created_at, updated_at
    """)
  KbArticle updateKb(@Param("id") long id, @Param("in") KbArticleInput input);

  @Delete("delete from support_kb_articles where id = #{id}")
  int deleteKb(long id);

  // ---- Tickets ----

  @Select("""
    insert into support_tickets(
      ticket_no, user_id, session_id, ticket_type, status, priority,
      subject, product_slug, product_title, sku_name, contact_channel, contact_value, details
    )
    values(
      #{ticketNo}, #{userId}, #{sessionId}, #{ticketType}, 'OPEN', 'NORMAL',
      #{subject}, #{productSlug}, #{productTitle}, #{skuName}, #{contactChannel}, #{contactValue}, #{details}
    )
    returning id
    """)
  long insertTicket(
    String ticketNo,
    long userId,
    Long sessionId,
    TicketType ticketType,
    String subject,
    String productSlug,
    String productTitle,
    String skuName,
    ContactChannel contactChannel,
    String contactValue,
    String details
  );

  @Select("""
    select t.id, t.ticket_no, t.user_id, u.username, t.session_id, s.session_no,
      t.ticket_type, t.status, t.priority, t.subject,
      t.product_slug, t.product_title, t.sku_name,
      t.contact_channel, t.contact_value, t.details,
      t.created_at, t.updated_at
    from support_tickets t
    join users u on u.id = t.user_id
    left join support_sessions s on s.id = t.session_id
    where t.ticket_no = #{ticketNo}
    """)
  TicketRow findTicket(String ticketNo);

  @Select("""
    <script>
    select t.ticket_no, u.username, t.ticket_type, t.status, t.priority, t.subject,
      t.product_slug, t.product_title, t.sku_name,
      (select count(*) from support_ticket_replies r where r.ticket_id = t.id) as reply_count,
      t.created_at, t.updated_at
    from support_tickets t
    join users u on u.id = t.user_id
    <where>
      <if test="userId != null">and t.user_id = #{userId}</if>
      <if test="status != null">and t.status = #{status}</if>
      <if test="type != null">and t.ticket_type = #{type}</if>
      <if test="q != null and q != ''">
        and (
          t.ticket_no ilike '%' || #{q} || '%'
          or t.subject ilike '%' || #{q} || '%'
          or u.username ilike '%' || #{q} || '%'
          or coalesce(t.product_title, '') ilike '%' || #{q} || '%'
        )
      </if>
    </where>
    order by t.updated_at desc, t.id desc
    limit 100
    </script>
    """)
  List<TicketSummaryRow> listTickets(
    @Param("userId") Long userId,
    @Param("status") TicketStatus status,
    @Param("type") TicketType type,
    @Param("q") String q
  );

  @Update("""
    update support_tickets
    set status = coalesce(#{status}, status),
        priority = coalesce(#{priority}, priority),
        updated_at = CURRENT_TIMESTAMP
    where id = #{id}
    """)
  void updateTicketStatus(long id, TicketStatus status, TicketPriority priority);

  @Select("""
    insert into support_ticket_replies(ticket_id, author_role, author_name, content)
    values(#{ticketId}, #{authorRole}, #{authorName}, #{content})
    returning id, author_role, author_name, content, created_at
    """)
  TicketReply insertReply(long ticketId, ReplyAuthorRole authorRole, String authorName, String content);

  @Select("""
    select id, author_role, author_name, content, created_at
    from support_ticket_replies
    where ticket_id = #{ticketId}
    order by id asc
    """)
  List<TicketReply> listReplies(long ticketId);

  // ---- Agent Metrics & Analytics ----

  @Insert("""
    insert into support_agent_runs(
      session_id, message_id, ai_mode, model, rounds,
      prompt_tokens, completion_tokens, total_tokens,
      latency_ms, tools_used, fallback_reason, user_query_preview
    )
    values(
      #{sessionId}, #{messageId}, #{aiMode}, #{model}, #{rounds},
      #{promptTokens}, #{completionTokens}, #{totalTokens},
      #{latencyMs}, #{toolsUsed}, #{fallbackReason}, #{userQueryPreview}
    )
    """)
  void insertAgentRun(
    long sessionId,
    Long messageId,
    String aiMode,
    String model,
    int rounds,
    int promptTokens,
    int completionTokens,
    int totalTokens,
    int latencyMs,
    String toolsUsed,
    String fallbackReason,
    String userQueryPreview
  );

  @Select("""
    select count(*) from support_sessions
    where created_at >= CURRENT_TIMESTAMP - (#{days} * interval '1 day')
    """)
  long countSessionsSince(int days);

  @Select("""
    select count(*) from support_sessions
    where handoff_requested = true
      and updated_at >= CURRENT_TIMESTAMP - (#{days} * interval '1 day')
    """)
  long countHandoffSessionsSince(int days);

  @Select("""
    select count(*) from support_messages
    where role = 'USER'
      and created_at >= CURRENT_TIMESTAMP - (#{days} * interval '1 day')
    """)
  long countUserMessagesSince(int days);

  @Select("select count(*) from support_tickets where status in ('OPEN', 'IN_PROGRESS', 'WAITING_USER')")
  long countOpenTickets();

  @Select("""
    select id, ai_mode, model, rounds, prompt_tokens, completion_tokens, total_tokens,
      latency_ms, tools_used, fallback_reason, user_query_preview, created_at
    from support_agent_runs
    where created_at >= CURRENT_TIMESTAMP - (#{days} * interval '1 day')
    order by id desc
    limit 2000
    """)
  List<AgentRunRow> listAgentRunsSince(int days);
}

package com.hanb1ng.shop.support;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

@SpringBootTest(
  properties = {
    "spring.datasource.url=jdbc:postgresql://localhost:${SHOP_DB_PORT:15432}/shop_test",
    "shop.support.deepseek.api-key=",
  }
)
@AutoConfigureMockMvc
@Transactional
class SupportApiTest {

  private static final String BASE = "/api/v1/support";
  private static final String ADMIN = "/api/v1/admin/support";
  private static final String GUEST_HEADER = "X-Support-Guest-Token";

  @Autowired
  MockMvc http;

  @Autowired
  ObjectMapper json;

  @Autowired
  JdbcTemplate db;

  @Autowired
  BCryptPasswordEncoder encoder;

  MockHttpServletRequestBuilder write(
    MockHttpServletRequestBuilder req,
    MockHttpSession session,
    String body
  ) throws Exception {
    var response = http
      .perform(get("/api/v1/auth/csrf").session(session))
      .andExpect(status().isOk())
      .andReturn()
      .getResponse();
    var token = json.readTree(response.getContentAsByteArray()).get("token").asText();
    return req.session(session).header("X-CSRF-TOKEN", token).contentType("application/json").content(body);
  }

  MockHttpSession login(String username, boolean admin) throws Exception {
    var session = new MockHttpSession();
    String password = UUID.randomUUID().toString();
    String body = json.writeValueAsString(Map.of("username", username, "password", password));
    if (admin) {
      db.update(
        "insert into users(username,password_hash,role) values (?,?,'ADMIN')",
        username,
        encoder.encode(password)
      );
    } else {
      http.perform(write(post("/api/v1/auth/register"), session, body)).andExpect(status().isCreated());
    }
    var result = http
      .perform(write(post("/api/v1/auth/login"), session, body))
      .andExpect(status().isOk())
      .andReturn();
    return (MockHttpSession) result.getRequest().getSession(false);
  }

  @Test
  void guestCanConsultAndOwnSessionButCannotAccessTickets() throws Exception {
    var guestHttpSession = new MockHttpSession();

    // Status & public KB available to guest
    http
      .perform(get(BASE + "/status"))
      .andExpect(status().isOk())
      .andExpect(jsonPath("$.aiMode").value("MOCK"))
      .andExpect(jsonPath("$.loggedIn").value(false));

    http
      .perform(get(BASE + "/kb"))
      .andExpect(status().isOk())
      .andExpect(jsonPath("$.length()").value(org.hamcrest.Matchers.greaterThanOrEqualTo(4)));

    // Guest cannot read or create tickets
    http.perform(get(BASE + "/tickets")).andExpect(status().isUnauthorized());
    http
      .perform(
        write(
          post(BASE + "/tickets"),
          guestHttpSession,
          """
          {"ticketType":"AFTER_SALES","subject":"测试工单","details":"详情"}
          """
        )
      )
      .andExpect(status().isUnauthorized());

    // Guest creates a chat session
    var created = http
      .perform(write(post(BASE + "/sessions"), guestHttpSession, """
        {"sourcePath":"/products"}
        """))
      .andExpect(status().isCreated())
      .andReturn();
    JsonNode sessionJson = json.readTree(created.getResponse().getContentAsByteArray());
    String sessionNo = sessionJson.get("sessionNo").asText();
    String guestToken = sessionJson.get("guestToken").asText();
    assertThat(guestToken).hasSizeGreaterThanOrEqualTo(32);

    // Without guest token -> cannot view session
    http.perform(get(BASE + "/sessions/" + sessionNo)).andExpect(status().isNotFound());
    http
      .perform(get(BASE + "/sessions/" + sessionNo).header(GUEST_HEADER, "wrong-token-1234567890"))
      .andExpect(status().isNotFound());

    // With valid guest token -> can send message and get tool-backed cards
    var sent = http
      .perform(
        write(
          post(BASE + "/sessions/" + sessionNo + "/messages").header(GUEST_HEADER, guestToken),
          guestHttpSession,
          """
          {"content":"帮我对比一下商品规格，顺便告诉我怎么联系人工付款和提交代充需求"}
          """
        )
      )
      .andExpect(status().isOk())
      .andExpect(jsonPath("$.assistantMessage.role").value("ASSISTANT"))
      .andExpect(jsonPath("$.assistantMessage.metadata.handoff.telegram").isNotEmpty())
      .andExpect(jsonPath("$.assistantMessage.metadata.ticketDraft.requiresLogin").value(true))
      .andReturn();
    assertThat(sent.getResponse().getContentAsString()).doesNotContain("referencePrice");

    // Guest can list own sessions with header
    http
      .perform(get(BASE + "/sessions").header(GUEST_HEADER, guestToken))
      .andExpect(status().isOk())
      .andExpect(jsonPath("$[0].sessionNo").value(sessionNo));
  }

  @Test
  @Transactional(propagation = Propagation.NOT_SUPPORTED)
  void guestCanStreamMessagesViaSse() throws Exception {
    var guestHttpSession = new MockHttpSession();
    var created = http
      .perform(write(post(BASE + "/sessions"), guestHttpSession, """
        {"sourcePath":"/products"}
        """))
      .andExpect(status().isCreated())
      .andReturn();
    JsonNode sessionJson = json.readTree(created.getResponse().getContentAsByteArray());
    String sessionNo = sessionJson.get("sessionNo").asText();
    String guestToken = sessionJson.get("guestToken").asText();
    try {
      var mvcResult = http
        .perform(
          write(
            post(BASE + "/sessions/" + sessionNo + "/messages/stream").header(GUEST_HEADER, guestToken),
            guestHttpSession,
            """
            {"content":"转人工怎么付款"}
            """
          )
        )
        .andExpect(request().asyncStarted())
        .andReturn();

      var sseResult = http
        .perform(asyncDispatch(mvcResult))
        .andExpect(status().isOk())
        .andReturn();
      String sseBody = sseResult.getResponse().getContentAsString();
      assertThat(sseBody).contains("event:start");
      assertThat(sseBody).contains("event:delta");
      assertThat(sseBody).contains("event:done");
    } finally {
      db.update("delete from support_sessions where session_no = ?::uuid", sessionNo);
    }
  }

  @Test
  void userCanClaimSessionAndManageOwnTicketsWithStrictIsolation() throws Exception {
    // 1. Guest starts a session
    var guestHttpSession = new MockHttpSession();
    var created = http
      .perform(write(post(BASE + "/sessions"), guestHttpSession, "{}"))
      .andExpect(status().isCreated())
      .andReturn();
    JsonNode sessionJson = json.readTree(created.getResponse().getContentAsByteArray());
    String sessionNo = sessionJson.get("sessionNo").asText();
    String guestToken = sessionJson.get("guestToken").asText();

    // 2. Alice logs in and claims the guest session
    var alice = login("alice_support", false);
    var bob = login("bob_support", false);

    http
      .perform(write(post(BASE + "/sessions/" + sessionNo + "/claim").header(GUEST_HEADER, guestToken), alice, ""))
      .andExpect(status().isOk())
      .andExpect(jsonPath("$.sessionNo").value(sessionNo));

    // Bob cannot view Alice's claimed session even with old guestToken
    http
      .perform(get(BASE + "/sessions/" + sessionNo).session(bob).header(GUEST_HEADER, guestToken))
      .andExpect(status().isNotFound());

    // 3. Alice creates a top-up request ticket
    var ticketRes = http
      .perform(
        write(
          post(BASE + "/tickets"),
          alice,
          """
          {
            "ticketType":"TOPUP_REQUEST",
            "subject":"ChatGPT Plus 月付代充",
            "details":"需要代充 1 个月，请联系我确认",
            "contactChannel":"TELEGRAM",
            "contactValue":"@alice_test",
            "sessionNo":"%s"
          }
          """.formatted(sessionNo)
        )
      )
      .andExpect(status().isCreated())
      .andExpect(jsonPath("$.ticketNo").value(org.hamcrest.Matchers.startsWith("RQ-")))
      .andExpect(jsonPath("$.status").value("OPEN"))
      .andReturn();
    String ticketNo = json.readTree(ticketRes.getResponse().getContentAsByteArray()).get("ticketNo").asText();

    // Bob cannot read, reply, or close Alice's ticket
    http.perform(get(BASE + "/tickets/" + ticketNo).session(bob)).andExpect(status().isNotFound());
    http
      .perform(write(post(BASE + "/tickets/" + ticketNo + "/replies"), bob, """
        {"content":"偷看"}
        """))
      .andExpect(status().isNotFound());
    http
      .perform(write(post(BASE + "/tickets/" + ticketNo + "/close"), bob, ""))
      .andExpect(status().isNotFound());

    // 4. Admin replies & resolves, Alice replies & closes
    var admin = login("admin_support", true);
    http.perform(get(ADMIN + "/tickets").session(alice)).andExpect(status().isForbidden());

    http
      .perform(
        write(
          post(ADMIN + "/tickets/" + ticketNo + "/replies"),
          admin,
          """
          {"content":"已收到需求，请在 Telegram 私信确认","status":"WAITING_USER"}
          """
        )
      )
      .andExpect(status().isOk())
      .andExpect(jsonPath("$.status").value("WAITING_USER"));

    http
      .perform(
        write(
          post(BASE + "/tickets/" + ticketNo + "/replies"),
          alice,
          """
          {"content":"已私信并完成沟通，谢谢"}
          """
        )
      )
      .andExpect(status().isOk())
      .andExpect(jsonPath("$.status").value("IN_PROGRESS"));

    http
      .perform(write(post(BASE + "/tickets/" + ticketNo + "/close"), alice, ""))
      .andExpect(status().isOk())
      .andExpect(jsonPath("$.status").value("CLOSED"));

    // 5. Admin KB CRUD
    var kbRes = http
      .perform(
        write(
          post(ADMIN + "/kb"),
          admin,
          """
          {
            "slug":"test-kb-entry",
            "title":"测试知识库",
            "category":"FAQ",
            "keywords":"测试,验证",
            "content":"这是一条测试知识库内容",
            "published":true,
            "sortOrder":5
          }
          """
        )
      )
      .andExpect(status().isCreated())
      .andReturn();
    long kbId = json.readTree(kbRes.getResponse().getContentAsByteArray()).get("id").asLong();
    http.perform(write(delete(ADMIN + "/kb/" + kbId), admin, "")).andExpect(status().isNoContent());

    // 6. Admin analytics endpoint
    http.perform(get(ADMIN + "/analytics?days=7").session(alice)).andExpect(status().isForbidden());
    http
      .perform(get(ADMIN + "/analytics?days=7").session(admin))
      .andExpect(status().isOk())
      .andExpect(jsonPath("$.days").value(7))
      .andExpect(jsonPath("$.totalSessions").isNumber());
  }
}

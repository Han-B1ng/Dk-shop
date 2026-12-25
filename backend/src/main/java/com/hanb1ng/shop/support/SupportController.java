package com.hanb1ng.shop.support;

import static com.hanb1ng.shop.support.SupportModels.*;

import jakarta.servlet.http.HttpServletResponse;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Size;
import java.security.Principal;
import java.util.List;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

@RestController
@RequestMapping("/api/v1/support")
public class SupportController {

  static final String GUEST_HEADER = "X-Support-Guest-Token";

  private final SupportService support;

  SupportController(SupportService support) {
    this.support = support;
  }

  private String username(Principal user) {
    return user == null ? null : user.getName();
  }

  @GetMapping("/status")
  public SupportStatus status(Principal user) {
    return support.status(username(user));
  }

  @GetMapping("/kb")
  public List<KbArticle> kb(@RequestParam(defaultValue = "") @Size(max = 120) String q) {
    return support.listPublicKb(q);
  }

  @PostMapping("/sessions")
  @ResponseStatus(HttpStatus.CREATED)
  public SessionDetail createSession(
    Principal user,
    @RequestHeader(value = GUEST_HEADER, required = false) String guestToken,
    @Valid @RequestBody(required = false) CreateSessionInput input
  ) {
    return support.createSession(username(user), guestToken, input);
  }

  @GetMapping("/sessions")
  public List<SessionSummary> listSessions(
    Principal user,
    @RequestHeader(value = GUEST_HEADER, required = false) String guestToken
  ) {
    return support.listSessions(username(user), guestToken);
  }

  @GetMapping("/sessions/{sessionNo}")
  public SessionDetail getSession(
    Principal user,
    @RequestHeader(value = GUEST_HEADER, required = false) String guestToken,
    @PathVariable UUID sessionNo
  ) {
    return support.getSession(sessionNo, username(user), guestToken);
  }

  @PostMapping("/sessions/{sessionNo}/messages")
  public SendMessageResult sendMessage(
    Principal user,
    @RequestHeader(value = GUEST_HEADER, required = false) String guestToken,
    @PathVariable UUID sessionNo,
    @Valid @RequestBody SendMessageInput input
  ) {
    return support.sendMessage(sessionNo, username(user), guestToken, input);
  }

  @PostMapping(value = "/sessions/{sessionNo}/messages/stream", produces = MediaType.TEXT_EVENT_STREAM_VALUE)
  public SseEmitter sendMessageStream(
    Principal user,
    @RequestHeader(value = GUEST_HEADER, required = false) String guestToken,
    @PathVariable UUID sessionNo,
    @Valid @RequestBody SendMessageInput input,
    HttpServletResponse response
  ) {
    response.setHeader("X-Accel-Buffering", "no");
    response.setHeader("Cache-Control", "no-cache, no-transform");
    return support.sendMessageStream(sessionNo, username(user), guestToken, input);
  }

  @PostMapping("/sessions/{sessionNo}/claim")
  public SessionSummary claimSession(
    Principal user,
    @RequestHeader(value = GUEST_HEADER, required = false) String guestToken,
    @PathVariable UUID sessionNo
  ) {
    return support.claimSession(sessionNo, user.getName(), guestToken);
  }

  @GetMapping("/tickets")
  public List<TicketSummary> listTickets(
    Principal user,
    @RequestParam(required = false) TicketStatus status
  ) {
    return support.listUserTickets(user.getName(), status);
  }

  @PostMapping("/tickets")
  @ResponseStatus(HttpStatus.CREATED)
  public TicketDetail createTicket(Principal user, @Valid @RequestBody CreateTicketInput input) {
    return support.createTicket(user.getName(), input);
  }

  @GetMapping("/tickets/{ticketNo}")
  public TicketDetail getTicket(Principal user, @PathVariable String ticketNo) {
    return support.getUserTicket(user.getName(), ticketNo);
  }

  @PostMapping("/tickets/{ticketNo}/replies")
  public TicketDetail replyTicket(
    Principal user,
    @PathVariable String ticketNo,
    @Valid @RequestBody TicketReplyInput input
  ) {
    return support.replyUserTicket(user.getName(), ticketNo, input);
  }

  @PostMapping("/tickets/{ticketNo}/close")
  public TicketDetail closeTicket(Principal user, @PathVariable String ticketNo) {
    return support.closeUserTicket(user.getName(), ticketNo);
  }
}

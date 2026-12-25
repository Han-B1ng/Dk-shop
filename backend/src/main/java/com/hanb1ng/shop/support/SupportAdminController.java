package com.hanb1ng.shop.support;

import static com.hanb1ng.shop.support.SupportModels.*;

import jakarta.validation.Valid;
import jakarta.validation.constraints.Size;
import java.security.Principal;
import java.util.List;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/v1/admin/support")
public class SupportAdminController {

  private final SupportService support;

  SupportAdminController(SupportService support) {
    this.support = support;
  }

  @GetMapping("/tickets")
  public List<TicketSummary> listTickets(
    @RequestParam(required = false) TicketStatus status,
    @RequestParam(required = false) TicketType type,
    @RequestParam(defaultValue = "") @Size(max = 120) String q
  ) {
    return support.listAdminTickets(status, type, q);
  }

  @GetMapping("/tickets/{ticketNo}")
  public TicketDetail getTicket(@PathVariable String ticketNo) {
    return support.getAdminTicket(ticketNo);
  }

  @PostMapping("/tickets/{ticketNo}/replies")
  public TicketDetail replyTicket(
    Principal admin,
    @PathVariable String ticketNo,
    @Valid @RequestBody TicketReplyInput input
  ) {
    return support.replyAdminTicket(admin.getName(), ticketNo, input);
  }

  @PutMapping("/tickets/{ticketNo}/status")
  public TicketDetail updateStatus(
    @PathVariable String ticketNo,
    @Valid @RequestBody UpdateTicketStatusInput input
  ) {
    return support.updateAdminTicketStatus(ticketNo, input);
  }

  @GetMapping("/kb")
  public List<KbArticle> listKb(@RequestParam(defaultValue = "") @Size(max = 120) String q) {
    return support.listAdminKb(q);
  }

  @PostMapping("/kb")
  @ResponseStatus(HttpStatus.CREATED)
  public KbArticle createKb(@Valid @RequestBody KbArticleInput input) {
    return support.createKb(input);
  }

  @PutMapping("/kb/{id}")
  public KbArticle updateKb(@PathVariable long id, @Valid @RequestBody KbArticleInput input) {
    return support.updateKb(id, input);
  }

  @DeleteMapping("/kb/{id}")
  @ResponseStatus(HttpStatus.NO_CONTENT)
  public void deleteKb(@PathVariable long id) {
    support.deleteKb(id);
  }

  @GetMapping("/analytics")
  public SupportAnalyticsSummary analytics(@RequestParam(defaultValue = "7") int days) {
    return support.adminAnalytics(days);
  }
}

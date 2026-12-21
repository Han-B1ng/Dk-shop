package com.hanb1ng.shop.ops;

import static com.hanb1ng.shop.ops.OpsModels.*;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import java.security.Principal;
import java.util.List;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/v1/service-requests")
public class ServiceRequestController {

  private static final CacheControl NO_STORE = CacheControl.noStore().mustRevalidate();

  private final ServiceRequestService service;

  ServiceRequestController(ServiceRequestService service) {
    this.service = service;
  }

  @PostMapping
  public ResponseEntity<CreateServiceRequestResponse> create(
    Principal user,
    HttpServletRequest request,
    @Valid @RequestBody CreateServiceRequestInput input
  ) {
    String username = user == null ? null : user.getName();
    String clientIp = extractClientIp(request);
    var created = service.create(username, clientIp, input);
    return ResponseEntity.status(HttpStatus.CREATED)
      .cacheControl(NO_STORE)
      .header("Pragma", "no-cache")
      .body(created);
  }

  @GetMapping("/lookup")
  public ResponseEntity<PublicServiceRequestView> lookup(
    @RequestParam @NotBlank @Size(max = 32) String requestNo,
    @RequestParam @NotBlank @Size(max = 160) String contact
  ) {
    return ResponseEntity.ok()
      .cacheControl(NO_STORE)
      .header("Pragma", "no-cache")
      .body(service.lookup(requestNo, contact));
  }

  @GetMapping("/mine")
  public ResponseEntity<List<PublicServiceRequestView>> mine(Principal user) {
    return ResponseEntity.ok()
      .cacheControl(NO_STORE)
      .header("Pragma", "no-cache")
      .body(service.listMine(user.getName()));
  }

  private static String extractClientIp(HttpServletRequest req) {
    String xff = req.getHeader("X-Forwarded-For");
    if (xff != null && !xff.isBlank()) {
      int comma = xff.indexOf(',');
      return (comma > 0 ? xff.substring(0, comma) : xff).trim();
    }
    String realIp = req.getHeader("X-Real-IP");
    if (realIp != null && !realIp.isBlank()) {
      return realIp.trim();
    }
    return req.getRemoteAddr();
  }
}

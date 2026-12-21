package com.hanb1ng.shop.ops;

import static com.hanb1ng.shop.ops.OpsModels.*;

import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.Size;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/v1/admin/service-requests")
public class ServiceRequestAdminController {

  private final ServiceRequestService service;

  ServiceRequestAdminController(ServiceRequestService service) {
    this.service = service;
  }

  @GetMapping
  public AdminServiceRequestPage list(
    @RequestParam(required = false) ServiceRequestStatus status,
    @RequestParam(defaultValue = "") @Size(max = 120) String q,
    @RequestParam(defaultValue = "1") @Min(1) @Max(10000) int page,
    @RequestParam(defaultValue = "20") @Min(1) @Max(100) int size
  ) {
    return service.listAdmin(status, q, page, size);
  }

  @PutMapping("/{id}")
  public AdminServiceRequestView update(
    @PathVariable long id,
    @Valid @RequestBody UpdateServiceRequestInput input
  ) {
    return service.updateAdmin(id, input);
  }
}

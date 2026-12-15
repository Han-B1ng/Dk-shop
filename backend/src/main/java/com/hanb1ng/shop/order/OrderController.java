package com.hanb1ng.shop.order;

import static com.hanb1ng.shop.order.OrderModels.*;

import jakarta.validation.Valid;
import java.nio.charset.StandardCharsets;
import java.security.Principal;
import java.util.List;
import java.util.UUID;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Profile;
import org.springframework.http.*;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/v1")
@Profile("!prod")
@ConditionalOnProperty(name = "shop.orders.enabled", havingValue = "true")
class OrderController {

  private final Orders orders;

  OrderController(Orders orders) {
    this.orders = orders;
  }

  @PostMapping("/orders")
  Order create(Principal user, @Valid @RequestBody Create input) {
    return orders.create(user.getName(), input);
  }

  @GetMapping("/orders")
  List<Order> list(Principal user) {
    return orders.list(user.getName());
  }

  @GetMapping("/orders/{no}")
  Order one(Principal user, @PathVariable UUID no) {
    return orders.own(user.getName(), no);
  }

  @PostMapping("/orders/{no}/cancel")
  Order cancel(Principal user, @PathVariable UUID no) {
    return orders.cancel(user.getName(), no);
  }

  @PostMapping("/orders/{no}/pay")
  Order pay(Principal user, @PathVariable UUID no, @Valid @RequestBody Pay input) {
    return orders.pay(user.getName(), no, input);
  }

  @GetMapping("/orders/{no}/download")
  ResponseEntity<byte[]> download(Principal user, @PathVariable UUID no) {
    byte[] body = orders.download(user.getName(), no).getBytes(StandardCharsets.UTF_8);
    return ResponseEntity.ok()
      .contentType(new MediaType("text", "plain", StandardCharsets.UTF_8))
      .cacheControl(CacheControl.noStore())
      .header(HttpHeaders.CONTENT_DISPOSITION, "attachment; filename=\"biuix-test-" + no + ".txt\"")
      .body(body);
  }

  @GetMapping("/admin/orders")
  List<Order> all() {
    return orders.list(null);
  }

  @PostMapping("/admin/orders/{no}/complete")
  Order complete(@PathVariable UUID no, @Valid @RequestBody Complete input) {
    return orders.complete(no, input);
  }

  @GetMapping("/admin/inventory")
  List<Inventory> inventory() {
    return orders.inventory();
  }

  @PostMapping("/admin/inventory")
  @ResponseStatus(HttpStatus.NO_CONTENT)
  void addCodes(@Valid @RequestBody AddCodes input) {
    orders.addCodes(input);
  }
}

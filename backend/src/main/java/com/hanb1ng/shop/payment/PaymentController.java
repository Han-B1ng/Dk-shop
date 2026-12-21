package com.hanb1ng.shop.payment;

import com.hanb1ng.shop.payment.PaymentModels.*;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import java.security.Principal;
import java.util.*;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/v1")
public class PaymentController {

  private final PaymentService payments;

  public PaymentController(PaymentService payments) {
    this.payments = payments;
  }

  @GetMapping("/payments/channels")
  public List<ChannelStatus> channels() {
    return payments.listChannels();
  }

  @PostMapping("/orders/{no}/payment")
  public InitiatePaymentResponse initiate(
    Principal user,
    @PathVariable UUID no,
    @Valid @RequestBody InitiatePaymentRequest input
  ) {
    return payments.initiatePayment(user.getName(), no, input.channel());
  }

  @PostMapping("/payments/notify/alipay")
  public ResponseEntity<String> alipayNotify(HttpServletRequest request) {
    Map<String, String> formParams = new LinkedHashMap<>();
    request.getParameterMap().forEach((k, vals) -> {
      if (vals != null && vals.length > 0) {
        formParams.put(k, vals[0]);
      }
    });
    return payments.handleWebhook(
      PaymentChannel.ALIPAY,
      new CallbackPayload(formParams, extractHeaders(request), null)
    );
  }

  @PostMapping("/payments/notify/wechat")
  public ResponseEntity<String> wechatNotify(
    HttpServletRequest request,
    @RequestBody(required = false) String rawBody
  ) {
    return payments.handleWebhook(
      PaymentChannel.WECHAT,
      new CallbackPayload(Map.of(), extractHeaders(request), rawBody)
    );
  }

  @GetMapping("/admin/payments")
  public List<PaymentTransactionView> adminList() {
    return payments.listRecentTransactions();
  }

  @PostMapping("/admin/payments/{paymentNo}/confirm")
  public PaymentTransactionView adminConfirmManual(
    Principal admin,
    @PathVariable String paymentNo,
    @Valid @RequestBody ManualConfirmRequest input
  ) {
    return payments.confirmManualPayment(admin.getName(), paymentNo, input);
  }

  private static Map<String, String> extractHeaders(HttpServletRequest request) {
    Map<String, String> headers = new LinkedHashMap<>();
    Enumeration<String> names = request.getHeaderNames();
    while (names != null && names.hasMoreElements()) {
      String name = names.nextElement();
      headers.put(name, request.getHeader(name));
    }
    return headers;
  }
}

package com.hanb1ng.shop.payment;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.Map;

public final class PaymentModels {

  public enum PaymentChannel {
    ALIPAY,
    WECHAT,
    MANUAL_QR,
  }

  public enum PaymentTxStatus {
    PENDING,
    PAID,
    FAILED,
    CLOSED,
    REFUNDED,
  }

  public record ChannelStatus(
    PaymentChannel channel,
    String label,
    boolean enabled,
    boolean configured,
    boolean manualConfirm
  ) {}

  public record InitiatePaymentRequest(@NotNull PaymentChannel channel) {}

  public record InitiatePaymentResponse(
    String paymentNo,
    String orderNo,
    PaymentChannel channel,
    PaymentTxStatus status,
    BigDecimal amount,
    @Schema(nullable = true) String payUrl,
    @Schema(nullable = true) String qrImageUrl,
    @Schema(nullable = true) String instructions,
    Instant expiresAt
  ) {}

  public record ManualConfirmRequest(
    @NotNull @DecimalMin("0") @Digits(integer = 10, fraction = 2) BigDecimal paidAmount,
    @Size(max = 120) String referenceNo,
    @Size(max = 300) String note
  ) {}

  public record PaymentTransactionView(
    String paymentNo,
    String orderNo,
    PaymentChannel channel,
    PaymentTxStatus status,
    BigDecimal amount,
    @Schema(nullable = true) String providerTradeNo,
    @Schema(nullable = true) String confirmedBy,
    @Schema(nullable = true) Instant paidAt,
    Instant createdAt
  ) {}

  public record PaymentCreateCommand(
    String paymentNo,
    String orderNo,
    String subject,
    BigDecimal amount,
    String notifyUrl,
    Instant expiresAt
  ) {}

  public record ProviderCreateResult(
    String payUrl,
    String qrImageUrl,
    String instructions
  ) {}

  public record CallbackPayload(
    Map<String, String> formParams,
    Map<String, String> headers,
    String rawBody
  ) {}

  public record CallbackVerification(
    boolean validSignature,
    boolean paid,
    String paymentNo,
    String providerTradeNo,
    BigDecimal paidAmount,
    String failureReason,
    Map<String, Object> sanitizedData
  ) {
    public static CallbackVerification invalid(String reason) {
      return new CallbackVerification(false, false, null, null, null, reason, Map.of());
    }

    public static CallbackVerification notPaid(
      String paymentNo,
      String providerTradeNo,
      BigDecimal paidAmount,
      String statusDesc,
      Map<String, Object> sanitized
    ) {
      return new CallbackVerification(true, false, paymentNo, providerTradeNo, paidAmount, statusDesc, sanitized);
    }

    public static CallbackVerification success(
      String paymentNo,
      String providerTradeNo,
      BigDecimal paidAmount,
      Map<String, Object> sanitized
    ) {
      return new CallbackVerification(true, true, paymentNo, providerTradeNo, paidAmount, null, sanitized);
    }
  }
}

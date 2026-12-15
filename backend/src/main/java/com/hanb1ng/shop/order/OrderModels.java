package com.hanb1ng.shop.order;

import com.fasterxml.jackson.core.JsonParser;
import com.fasterxml.jackson.core.JsonToken;
import com.fasterxml.jackson.databind.DeserializationContext;
import com.fasterxml.jackson.databind.annotation.JsonDeserialize;
import com.fasterxml.jackson.databind.deser.std.StdScalarDeserializer;
import com.hanb1ng.shop.product.Models.Delivery;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.*;
import java.io.IOException;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.Map;

public final class OrderModels {

  public enum Status { PENDING_PAYMENT, PROCESSING, COMPLETED, CANCELLED, CLOSED }
  public enum PaymentStatus { UNPAID, PAID }
  public enum DeliveryStatus { PENDING, PROCESSING, DELIVERED, UNKNOWN, MANUAL_REVIEW, FAILED }
  public enum Scenario { SUCCESS, FAIL, TIMEOUT }
  public enum PaymentResult { SUCCESS, FAIL }

  public record Create(
    @NotBlank @Size(max = 120) String slug,
    @NotBlank @Size(max = 100) String skuName,
    @NotNull @DecimalMin("0") @Digits(integer = 10, fraction = 2) BigDecimal expectedPrice,
    @NotBlank @Size(max = 255) String contact,
    @JsonDeserialize(contentUsing = TextValue.class)
    @NotNull @Size(max = 20) Map<@Pattern(regexp = "[a-zA-Z0-9_]{1,40}") String, @NotNull @Size(max = 2000) String> fields,
    @NotNull @Pattern(regexp = "[0-9a-fA-F]{8}(-[0-9a-fA-F]{4}){3}-[0-9a-fA-F]{12}") String requestId
  ) {}

  public record Pay(
    @NotNull @DecimalMin("0") @Digits(integer = 10, fraction = 2) BigDecimal amount,
    @NotNull Scenario scenario
  ) {}

  public record Complete(@NotBlank @Size(max = 4000) String content) {}

  public record AddCodes(
    @NotBlank @Size(max = 120) String slug,
    @NotBlank @Size(max = 100) String skuName,
    @NotEmpty @Size(max = 100) List<@NotBlank @Size(max = 500) String> codes
  ) {}

  public record Inventory(String slug, String skuName, long available, long used) {}
  public record Event(Instant at, String message) {}
  public record Payment(Instant at, BigDecimal amount, PaymentResult status) {}

  public record Order(
    String orderNo,
    String slug,
    String title,
    String skuName,
    BigDecimal amount,
    String contact,
    Map<String, String> fields,
    Delivery deliveryType,
    Status status,
    PaymentStatus paymentStatus,
    DeliveryStatus deliveryStatus,
    Instant createdAt,
    Instant expiresAt,
    @Schema(nullable = true) String content,
    List<Event> events,
    List<Payment> payments
  ) {}

  static final class TextValue extends StdScalarDeserializer<String> {
    TextValue() {
      super(String.class);
    }

    @Override
    public String deserialize(JsonParser parser, DeserializationContext context) throws IOException {
      if (parser.hasToken(JsonToken.VALUE_STRING)) return parser.getText();
      return (String) context.handleUnexpectedToken(String.class, parser);
    }
  }
}

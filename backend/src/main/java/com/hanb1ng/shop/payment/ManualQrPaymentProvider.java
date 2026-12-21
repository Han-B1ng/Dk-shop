package com.hanb1ng.shop.payment;

import com.hanb1ng.shop.payment.PaymentModels.*;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;

@Component
public class ManualQrPaymentProvider implements PaymentProvider {

  private final PaymentProperties properties;

  public ManualQrPaymentProvider(PaymentProperties properties) {
    this.properties = properties;
  }

  @Override
  public PaymentChannel channel() {
    return PaymentChannel.MANUAL_QR;
  }

  @Override
  public String displayName() {
    return "人工核验收款码";
  }

  @Override
  public boolean isEnabled() {
    return properties.isEnabled() && properties.getManualQr().isEnabled();
  }

  @Override
  public boolean isConfigured() {
    return true;
  }

  @Override
  public boolean isManualConfirm() {
    return true;
  }

  @Override
  public ProviderCreateResult createPayment(PaymentCreateCommand command) {
    var cfg = properties.getManualQr();
    String qrUrl = cfg.getQrImageUrl().isBlank() ? null : cfg.getQrImageUrl();
    String instructions = cfg.getInstructions() + "（付款单号：" + command.paymentNo() + "）";
    return new ProviderCreateResult(null, qrUrl, instructions);
  }

  @Override
  public CallbackVerification verifyCallback(CallbackPayload payload) {
    return CallbackVerification.invalid("人工核验渠道不支持外部回调，请使用管理员后台确认接口");
  }

  @Override
  public String successAckBody() {
    return "ok";
  }

  @Override
  public MediaType ackMediaType() {
    return MediaType.TEXT_PLAIN;
  }
}

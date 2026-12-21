package com.hanb1ng.shop.payment;

import com.hanb1ng.shop.payment.PaymentModels.CallbackPayload;
import com.hanb1ng.shop.payment.PaymentModels.CallbackVerification;
import com.hanb1ng.shop.payment.PaymentModels.PaymentChannel;
import com.hanb1ng.shop.payment.PaymentModels.PaymentCreateCommand;
import com.hanb1ng.shop.payment.PaymentModels.ProviderCreateResult;
import org.springframework.http.MediaType;

public interface PaymentProvider {
  PaymentChannel channel();

  String displayName();

  boolean isEnabled();

  boolean isConfigured();

  boolean isManualConfirm();

  ProviderCreateResult createPayment(PaymentCreateCommand command);

  CallbackVerification verifyCallback(CallbackPayload payload);

  String successAckBody();

  MediaType ackMediaType();
}

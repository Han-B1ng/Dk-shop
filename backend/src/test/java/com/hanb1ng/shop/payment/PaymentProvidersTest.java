package com.hanb1ng.shop.payment;

import static org.assertj.core.api.Assertions.assertThat;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.hanb1ng.shop.payment.PaymentModels.*;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.time.Instant;
import java.util.*;
import javax.crypto.Cipher;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.SecretKeySpec;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

class PaymentProvidersTest {

  private static final ObjectMapper JSON = new ObjectMapper();
  private static String privateKeyBase64;
  private static String publicKeyBase64;

  @BeforeAll
  static void generateKeys() throws Exception {
    KeyPairGenerator gen = KeyPairGenerator.getInstance("RSA");
    gen.initialize(2048);
    KeyPair pair = gen.generateKeyPair();
    privateKeyBase64 = Base64.getEncoder().encodeToString(pair.getPrivate().getEncoded());
    publicKeyBase64 = Base64.getEncoder().encodeToString(pair.getPublic().getEncoded());
  }

  @Test
  void alipayRsa2VerifySuccessTamperAndNonPaid() throws Exception {
    var props = new PaymentProperties();
    props.setEnabled(true);
    props.getAlipay().setEnabled(true);
    props.getAlipay().setAppId("2026000123456789");
    props.getAlipay().setPrivateKey(privateKeyBase64);
    props.getAlipay().setAlipayPublicKey(publicKeyBase64);

    var provider = new AlipayPaymentProvider(props, JSON);

    Map<String, String> params = new TreeMap<>();
    params.put("app_id", "2026000123456789");
    params.put("out_trade_no", "AP20261221120000123456");
    params.put("trade_no", "20261221220014998877");
    params.put("trade_status", "TRADE_SUCCESS");
    params.put("total_amount", "125.00");
    String sign = PaymentCrypto.signSha256WithRsa(AlipayPaymentProvider.buildSignContent(params), privateKeyBase64);
    params.put("sign_type", "RSA2");
    params.put("sign", sign);

    CallbackVerification ok = provider.verifyCallback(new CallbackPayload(params, Map.of(), null));
    assertThat(ok.validSignature()).isTrue();
    assertThat(ok.paid()).isTrue();
    assertThat(ok.paymentNo()).isEqualTo("AP20261221120000123456");
    assertThat(ok.providerTradeNo()).isEqualTo("20261221220014998877");
    assertThat(ok.paidAmount()).isEqualByComparingTo("125.00");

    // Tampered amount must fail signature check
    Map<String, String> tampered = new TreeMap<>(params);
    tampered.put("total_amount", "0.01");
    assertThat(provider.verifyCallback(new CallbackPayload(tampered, Map.of(), null)).validSignature()).isFalse();

    // Non-paid status with valid signature
    Map<String, String> pending = new TreeMap<>();
    pending.put("app_id", "2026000123456789");
    pending.put("out_trade_no", "AP20261221120000123456");
    pending.put("trade_no", "20261221220014998877");
    pending.put("trade_status", "WAIT_BUYER_PAY");
    pending.put("total_amount", "125.00");
    pending.put("sign", PaymentCrypto.signSha256WithRsa(AlipayPaymentProvider.buildSignContent(pending), privateKeyBase64));
    pending.put("sign_type", "RSA2");
    CallbackVerification wait = provider.verifyCallback(new CallbackPayload(pending, Map.of(), null));
    assertThat(wait.validSignature()).isTrue();
    assertThat(wait.paid()).isFalse();
  }

  @Test
  void wechatApiV3VerifyDecryptAndReplayProtection() throws Exception {
    String apiV3Key = "0123456789abcdef0123456789abcdef"; // 32 bytes
    var props = new PaymentProperties();
    props.setEnabled(true);
    props.getWechat().setEnabled(true);
    props.getWechat().setMchId("1600000001");
    props.getWechat().setAppId("wx1234567890abcdef");
    props.getWechat().setMchSerialNo("SERIAL001");
    props.getWechat().setPrivateKey(privateKeyBase64);
    props.getWechat().setApiV3Key(apiV3Key);
    props.getWechat().setPlatformPublicKey(publicKeyBase64);

    var provider = new WechatPaymentProvider(props, JSON);

    String plainTx = JSON.writeValueAsString(Map.of(
      "mchid", "1600000001",
      "out_trade_no", "WX20261221120000654321",
      "transaction_id", "4200001999202612210001",
      "trade_state", "SUCCESS",
      "amount", Map.of("total", 12500, "currency", "CNY")
    ));
    String resNonce = "123456789012"; // 12 bytes
    String aad = "transaction";
    String ciphertext = encryptAesGcm(apiV3Key, resNonce, aad, plainTx);

    String rawBody = JSON.writeValueAsString(Map.of(
      "event_type", "TRANSACTION.SUCCESS",
      "resource", Map.of(
        "algorithm", "AEAD_AES_256_GCM",
        "ciphertext", ciphertext,
        "nonce", resNonce,
        "associated_data", aad
      )
    ));

    String ts = Long.toString(Instant.now().getEpochSecond());
    String hdrNonce = "nonce-abc-123";
    String sig = PaymentCrypto.signSha256WithRsa(ts + "\n" + hdrNonce + "\n" + rawBody + "\n", privateKeyBase64);
    Map<String, String> headers = Map.of(
      "Wechatpay-Timestamp", ts,
      "Wechatpay-Nonce", hdrNonce,
      "Wechatpay-Signature", sig
    );

    CallbackVerification ok = provider.verifyCallback(new CallbackPayload(Map.of(), headers, rawBody));
    assertThat(ok.validSignature()).isTrue();
    assertThat(ok.paid()).isTrue();
    assertThat(ok.paymentNo()).isEqualTo("WX20261221120000654321");
    assertThat(ok.providerTradeNo()).isEqualTo("4200001999202612210001");
    assertThat(ok.paidAmount()).isEqualByComparingTo("125.00");

    // Stale timestamp (> 5 minutes) must be rejected
    String staleTs = Long.toString(Instant.now().minusSeconds(600).getEpochSecond());
    String staleSig = PaymentCrypto.signSha256WithRsa(staleTs + "\n" + hdrNonce + "\n" + rawBody + "\n", privateKeyBase64);
    CallbackVerification stale = provider.verifyCallback(new CallbackPayload(
      Map.of(),
      Map.of("Wechatpay-Timestamp", staleTs, "Wechatpay-Nonce", hdrNonce, "Wechatpay-Signature", staleSig),
      rawBody
    ));
    assertThat(stale.validSignature()).isFalse();
  }

  @Test
  void manualQrCreatesInstructionsAndRejectsExternalWebhooks() {
    var props = new PaymentProperties();
    props.setEnabled(true);
    props.getManualQr().setEnabled(true);
    props.getManualQr().setQrImageUrl("https://shop.biuix.com/qr/pay.png");

    var provider = new ManualQrPaymentProvider(props);
    var res = provider.createPayment(new PaymentCreateCommand(
      "MQ20261221120000111111",
      UUID.randomUUID().toString(),
      "ChatGPT Plus",
      new BigDecimal("125.00"),
      "",
      Instant.now().plusSeconds(900)
    ));
    assertThat(res.qrImageUrl()).isEqualTo("https://shop.biuix.com/qr/pay.png");
    assertThat(res.instructions()).contains("MQ20261221120000111111");
    assertThat(provider.verifyCallback(new CallbackPayload(Map.of(), Map.of(), "")).validSignature()).isFalse();
  }

  private static String encryptAesGcm(String key, String nonce, String aad, String plain) throws Exception {
    Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
    cipher.init(
      Cipher.ENCRYPT_MODE,
      new SecretKeySpec(key.getBytes(StandardCharsets.UTF_8), "AES"),
      new GCMParameterSpec(128, nonce.getBytes(StandardCharsets.UTF_8))
    );
    cipher.updateAAD(aad.getBytes(StandardCharsets.UTF_8));
    return Base64.getEncoder().encodeToString(cipher.doFinal(plain.getBytes(StandardCharsets.UTF_8)));
  }
}

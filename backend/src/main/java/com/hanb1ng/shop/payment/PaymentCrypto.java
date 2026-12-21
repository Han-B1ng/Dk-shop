package com.hanb1ng.shop.payment;

import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.KeyFactory;
import java.security.PrivateKey;
import java.security.PublicKey;
import java.security.Signature;
import java.security.spec.PKCS8EncodedKeySpec;
import java.security.spec.X509EncodedKeySpec;
import java.util.Base64;
import javax.crypto.Cipher;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.SecretKeySpec;

final class PaymentCrypto {

  private static final int GCM_TAG_BITS = 128;

  private PaymentCrypto() {}

  static PrivateKey parsePkcs8PrivateKey(String pemOrBase64) throws GeneralSecurityException {
    byte[] der = Base64.getDecoder().decode(stripPem(pemOrBase64));
    return KeyFactory.getInstance("RSA").generatePrivate(new PKCS8EncodedKeySpec(der));
  }

  static PublicKey parseX509PublicKey(String pemOrBase64) throws GeneralSecurityException {
    byte[] der = Base64.getDecoder().decode(stripPem(pemOrBase64));
    return KeyFactory.getInstance("RSA").generatePublic(new X509EncodedKeySpec(der));
  }

  static String signSha256WithRsa(String content, String privateKeyPem) throws GeneralSecurityException {
    Signature signature = Signature.getInstance("SHA256withRSA");
    signature.initSign(parsePkcs8PrivateKey(privateKeyPem));
    signature.update(content.getBytes(StandardCharsets.UTF_8));
    return Base64.getEncoder().encodeToString(signature.sign());
  }

  static boolean verifySha256WithRsa(String content, String base64Signature, String publicKeyPem) {
    if (content == null || base64Signature == null || base64Signature.isBlank() || publicKeyPem == null || publicKeyPem.isBlank()) {
      return false;
    }
    try {
      Signature signature = Signature.getInstance("SHA256withRSA");
      signature.initVerify(parseX509PublicKey(publicKeyPem));
      signature.update(content.getBytes(StandardCharsets.UTF_8));
      byte[] sigBytes = Base64.getDecoder().decode(base64Signature.trim());
      return signature.verify(sigBytes);
    } catch (GeneralSecurityException | IllegalArgumentException e) {
      return false;
    }
  }

  static String decryptAesGcm(String apiV3Key, String nonce, String associatedData, String ciphertextBase64)
    throws GeneralSecurityException {
    byte[] keyBytes = apiV3Key.getBytes(StandardCharsets.UTF_8);
    if (keyBytes.length != 32) {
      throw new GeneralSecurityException("APIv3 key must be 32 bytes");
    }
    Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
    SecretKeySpec key = new SecretKeySpec(keyBytes, "AES");
    GCMParameterSpec spec = new GCMParameterSpec(GCM_TAG_BITS, nonce.getBytes(StandardCharsets.UTF_8));
    cipher.init(Cipher.DECRYPT_MODE, key, spec);
    if (associatedData != null && !associatedData.isEmpty()) {
      cipher.updateAAD(associatedData.getBytes(StandardCharsets.UTF_8));
    }
    byte[] plain = cipher.doFinal(Base64.getDecoder().decode(ciphertextBase64));
    return new String(plain, StandardCharsets.UTF_8);
  }

  private static String stripPem(String pem) {
    return pem
      .replaceAll("-----BEGIN [^-]+-----", "")
      .replaceAll("-----END [^-]+-----", "")
      .replaceAll("\\s+", "");
  }
}

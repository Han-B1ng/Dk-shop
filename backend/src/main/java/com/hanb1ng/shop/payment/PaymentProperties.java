package com.hanb1ng.shop.payment;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

@Component
@ConfigurationProperties(prefix = "shop.payment")
public class PaymentProperties {

  private boolean enabled = false;
  private String notifyBaseUrl = "";
  private Alipay alipay = new Alipay();
  private Wechat wechat = new Wechat();
  private ManualQr manualQr = new ManualQr();

  public boolean isEnabled() {
    return enabled;
  }

  public void setEnabled(boolean enabled) {
    this.enabled = enabled;
  }

  public String getNotifyBaseUrl() {
    return notifyBaseUrl;
  }

  public void setNotifyBaseUrl(String notifyBaseUrl) {
    this.notifyBaseUrl = notifyBaseUrl == null ? "" : notifyBaseUrl.trim();
  }

  public Alipay getAlipay() {
    return alipay;
  }

  public void setAlipay(Alipay alipay) {
    this.alipay = alipay;
  }

  public Wechat getWechat() {
    return wechat;
  }

  public void setWechat(Wechat wechat) {
    this.wechat = wechat;
  }

  public ManualQr getManualQr() {
    return manualQr;
  }

  public void setManualQr(ManualQr manualQr) {
    this.manualQr = manualQr;
  }

  public static class Alipay {
    private boolean enabled = false;
    private String appId = "";
    private String privateKey = "";
    private String alipayPublicKey = "";
    private String gatewayUrl = "https://openapi.alipay.com/gateway.do";

    public boolean isEnabled() {
      return enabled;
    }

    public void setEnabled(boolean enabled) {
      this.enabled = enabled;
    }

    public String getAppId() {
      return appId;
    }

    public void setAppId(String appId) {
      this.appId = appId == null ? "" : appId.trim();
    }

    public String getPrivateKey() {
      return privateKey;
    }

    public void setPrivateKey(String privateKey) {
      this.privateKey = privateKey == null ? "" : privateKey.trim();
    }

    public String getAlipayPublicKey() {
      return alipayPublicKey;
    }

    public void setAlipayPublicKey(String alipayPublicKey) {
      this.alipayPublicKey = alipayPublicKey == null ? "" : alipayPublicKey.trim();
    }

    public String getGatewayUrl() {
      return gatewayUrl;
    }

    public void setGatewayUrl(String gatewayUrl) {
      this.gatewayUrl = gatewayUrl == null ? "" : gatewayUrl.trim();
    }

    public boolean isConfigured() {
      return !appId.isBlank() && !privateKey.isBlank() && !alipayPublicKey.isBlank();
    }
  }

  public static class Wechat {
    private boolean enabled = false;
    private String mchId = "";
    private String appId = "";
    private String mchSerialNo = "";
    private String privateKey = "";
    private String apiV3Key = "";
    private String platformPublicKey = "";
    private String apiBaseUrl = "https://api.mch.weixin.qq.com";

    public boolean isEnabled() {
      return enabled;
    }

    public void setEnabled(boolean enabled) {
      this.enabled = enabled;
    }

    public String getMchId() {
      return mchId;
    }

    public void setMchId(String mchId) {
      this.mchId = mchId == null ? "" : mchId.trim();
    }

    public String getAppId() {
      return appId;
    }

    public void setAppId(String appId) {
      this.appId = appId == null ? "" : appId.trim();
    }

    public String getMchSerialNo() {
      return mchSerialNo;
    }

    public void setMchSerialNo(String mchSerialNo) {
      this.mchSerialNo = mchSerialNo == null ? "" : mchSerialNo.trim();
    }

    public String getPrivateKey() {
      return privateKey;
    }

    public void setPrivateKey(String privateKey) {
      this.privateKey = privateKey == null ? "" : privateKey.trim();
    }

    public String getApiV3Key() {
      return apiV3Key;
    }

    public void setApiV3Key(String apiV3Key) {
      this.apiV3Key = apiV3Key == null ? "" : apiV3Key.trim();
    }

    public String getPlatformPublicKey() {
      return platformPublicKey;
    }

    public void setPlatformPublicKey(String platformPublicKey) {
      this.platformPublicKey = platformPublicKey == null ? "" : platformPublicKey.trim();
    }

    public String getApiBaseUrl() {
      return apiBaseUrl;
    }

    public void setApiBaseUrl(String apiBaseUrl) {
      this.apiBaseUrl = apiBaseUrl == null ? "" : apiBaseUrl.trim();
    }

    public boolean isConfigured() {
      return !mchId.isBlank()
        && !appId.isBlank()
        && !mchSerialNo.isBlank()
        && !privateKey.isBlank()
        && apiV3Key.length() == 32
        && !platformPublicKey.isBlank();
    }
  }

  public static class ManualQr {
    private boolean enabled = true;
    private String qrImageUrl = "";
    private String instructions = "请扫码完成付款并在备注中填写付款单号，付款后等待管理员人工核验确认";

    public boolean isEnabled() {
      return enabled;
    }

    public void setEnabled(boolean enabled) {
      this.enabled = enabled;
    }

    public String getQrImageUrl() {
      return qrImageUrl;
    }

    public void setQrImageUrl(String qrImageUrl) {
      this.qrImageUrl = qrImageUrl == null ? "" : qrImageUrl.trim();
    }

    public String getInstructions() {
      return instructions;
    }

    public void setInstructions(String instructions) {
      this.instructions = instructions == null ? "" : instructions.trim();
    }
  }
}

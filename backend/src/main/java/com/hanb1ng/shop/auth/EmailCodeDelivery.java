package com.hanb1ng.shop.auth;

import java.util.Properties;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.mail.SimpleMailMessage;
import org.springframework.mail.javamail.JavaMailSenderImpl;
import org.springframework.stereotype.Component;

@Component
public class EmailCodeDelivery {
  private static final Logger log = LoggerFactory.getLogger(EmailCodeDelivery.class);
  private final JavaMailSenderImpl sender;
  private final String from;

  EmailCodeDelivery(
    @Value("${shop.mail.host:}") String host,
    @Value("${shop.mail.port:587}") int port,
    @Value("${shop.mail.username:}") String username,
    @Value("${shop.mail.password:}") String password,
    @Value("${shop.mail.from:}") String from,
    @Value("${shop.mail.starttls:true}") boolean startTls,
    @Value("${shop.mail.ssl:false}") boolean ssl
  ) {
    this.from = from;
    sender = new JavaMailSenderImpl();
    sender.setHost(host);
    sender.setPort(port);
    sender.setUsername(username);
    sender.setPassword(password);
    Properties options = sender.getJavaMailProperties();
    options.setProperty("mail.smtp.auth", Boolean.toString(!username.isBlank()));
    options.setProperty("mail.smtp.starttls.enable", Boolean.toString(startTls && !ssl));
    options.setProperty("mail.smtp.starttls.required", Boolean.toString(startTls && !ssl));
    options.setProperty("mail.smtp.ssl.enable", Boolean.toString(ssl));
    options.setProperty("mail.smtp.ssl.checkserveridentity", "true");
    options.setProperty("mail.smtp.connectiontimeout", "5000");
    options.setProperty("mail.smtp.timeout", "5000");
    options.setProperty("mail.smtp.writetimeout", "5000");
  }

  public boolean isConfigured() {
    return sender.getHost() != null && !sender.getHost().isBlank() && from != null && !from.isBlank();
  }

  public boolean sendPlainText(String to, String subject, String body) {
    if (!isConfigured() || to == null || to.isBlank()) {
      return false;
    }
    var message = new SimpleMailMessage();
    message.setFrom(from);
    message.setTo(to.strip());
    message.setSubject(subject);
    message.setText(body);
    try {
      sender.send(message);
      return true;
    } catch (RuntimeException failure) {
      log.warn("运营邮件发送失败");
      return false;
    }
  }

  void send(String email, EmailCodes.Purpose purpose, String code) {
    if (!isConfigured()) {
      log.warn("验证码邮件未发送，SMTP 主机或发件地址缺失");
      return;
    }
    var message = new SimpleMailMessage();
    message.setFrom(from);
    message.setTo(email);
    message.setSubject(switch (purpose) {
      case REGISTER -> "商城注册验证码";
      case RESET -> "商城密码重置验证码";
      case ADMIN_LOGIN -> "商城管理后台登录验证码";
    });
    message.setText("验证码为 " + code + "，10 分钟内有效，仅可使用一次。请勿向他人透露。");
    try {
      sender.send(message);
    } catch (RuntimeException failure) {
      log.warn("验证码邮件发送失败");
    }
  }
}

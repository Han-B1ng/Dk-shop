package com.hanb1ng.shop.order;

import org.springframework.context.annotation.Condition;
import org.springframework.context.annotation.ConditionContext;
import org.springframework.core.env.Environment;
import org.springframework.core.env.Profiles;
import org.springframework.core.type.AnnotatedTypeMetadata;

final class OrdersEnabledCondition implements Condition {

  @Override
  public boolean matches(ConditionContext context, AnnotatedTypeMetadata metadata) {
    Environment env = context.getEnvironment();
    boolean paymentEnabled = env.getProperty("shop.payment.enabled", Boolean.class, false);
    if (paymentEnabled) return true;
    boolean simulatedEnabled = env.getProperty("shop.orders.enabled", Boolean.class, false);
    return simulatedEnabled && !env.acceptsProfiles(Profiles.of("prod"));
  }
}

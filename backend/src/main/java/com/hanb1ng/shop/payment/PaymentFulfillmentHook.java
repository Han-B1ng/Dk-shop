package com.hanb1ng.shop.payment;

import com.hanb1ng.shop.product.Models.Delivery;
import java.util.UUID;

public interface PaymentFulfillmentHook {
  void onOrderPaid(UUID orderNo, Delivery deliveryType);
}

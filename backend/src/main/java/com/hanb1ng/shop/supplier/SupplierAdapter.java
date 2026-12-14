package com.hanb1ng.shop.supplier;

import org.springframework.stereotype.Component;

public interface SupplierAdapter {
  boolean available(long productId);
}

@Component
class MockSupplier implements SupplierAdapter {

  @Override
  public boolean available(long productId) {
    return false;
  }
}

package com.hanb1ng.shop.product;

import static com.hanb1ng.shop.product.Models.*;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.*;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.hanb1ng.shop.supplier.SupplierAdapter;
import java.math.BigDecimal;
import java.util.List;
import org.junit.jupiter.api.Test;

class SupplierFailureTest {

  @Test
  void unavailableSupplierDoesNotBlockSelfManagedItems() {
    var supplier = mock(SupplierAdapter.class);
    when(supplier.available(1L)).thenThrow(new IllegalStateException("internal provider failure"));
    var catalog = new Catalog(mock(CatalogMapper.class), supplier, new ObjectMapper());
    var skus = List.of(new Sku("A", BigDecimal.ONE, 1));
    assertThat(catalog.reason(row(Source.SUPPLIER), skus)).isEqualTo(
      SupplierAdapter.DEFAULT_UNAVAILABLE_REASON
    );
    assertThat(catalog.reason(row(Source.SELF), skus)).isNull();
    verify(supplier, times(1)).available(1L);
  }

  @Test
  void usesSupplierSpecificUnavailableReasonWhenInactive() {
    var supplier = mock(SupplierAdapter.class);
    when(supplier.available(1L)).thenReturn(false);
    when(supplier.unavailableReason(1L)).thenReturn(SupplierAdapter.OUT_OF_STOCK_REASON);
    var catalog = new Catalog(mock(CatalogMapper.class), supplier, new ObjectMapper());
    var skus = List.of(new Sku("A", BigDecimal.ONE, 1));
    assertThat(catalog.reason(row(Source.SUPPLIER), skus)).isEqualTo(
      SupplierAdapter.OUT_OF_STOCK_REASON
    );
  }

  private Row row(Source source) {
    return new Row(
      1L,
      2L,
      "test",
      "商品",
      "摘要",
      null,
      null,
      null,
      "",
      null,
      source,
      Pricing.FIXED,
      Delivery.DOWNLOAD,
      Status.PUBLISHED,
      false,
      100,
      FulfillmentTag.ACCOUNT,
      null,
      null,
      null,
      false,
      null,
      false
    );
  }
}

package com.hanb1ng.shop.supplier;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.hanb1ng.shop.supplier.HongyuClient.SupplierFetchException;
import java.io.IOException;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.net.http.HttpTimeoutException;
import org.junit.jupiter.api.Test;

class HongyuClientRetryTest {

  private static final String VALID_CATALOG_JSON = """
    {
      "code": 200,
      "data": [
        {
          "id": "51",
          "name": "ChatGPT Plus 官方直充月卡",
          "price": "149.00",
          "status": 1,
          "hide": 0,
          "allow_distribution": 1,
          "stock_state": 1,
          "stock": "有货",
          "category": { "name": "OpenAI" },
          "tags_list": ["官方直充"]
        }
      ]
    }
    """;

  @SuppressWarnings("unchecked")
  private static HttpResponse<String> mockResponse(int statusCode, String body) {
    HttpResponse<String> res = mock(HttpResponse.class);
    when(res.statusCode()).thenReturn(statusCode);
    when(res.body()).thenReturn(body);
    return res;
  }

  @Test
  @SuppressWarnings("unchecked")
  void retriesOnceOnTransientHttpTimeoutAndSucceeds() throws Exception {
    HttpClient http = mock(HttpClient.class);
    SupplierMapper db = mock(SupplierMapper.class);
    var okResponse = mockResponse(200, VALID_CATALOG_JSON);
    when(http.send(any(HttpRequest.class), any(HttpResponse.BodyHandler.class)))
      .thenThrow(new HttpTimeoutException("request timed out"))
      .thenReturn(okResponse);

    var client = new HongyuClient(new ObjectMapper(), db, http, "https://hongyuhub.com", "", "", 0L);
    var items = client.fetchPublicCatalog(true);

    assertThat(items).hasSize(1);
    assertThat(items.getFirst().externalId()).isEqualTo("51");
    verify(http, times(2)).send(any(HttpRequest.class), any(HttpResponse.BodyHandler.class));
  }

  @Test
  @SuppressWarnings("unchecked")
  void retriesOnceOnTransientIoExceptionAndSucceeds() throws Exception {
    HttpClient http = mock(HttpClient.class);
    SupplierMapper db = mock(SupplierMapper.class);
    var okResponse = mockResponse(200, VALID_CATALOG_JSON);
    when(http.send(any(HttpRequest.class), any(HttpResponse.BodyHandler.class)))
      .thenThrow(new IOException("connection reset by peer"))
      .thenReturn(okResponse);

    var client = new HongyuClient(new ObjectMapper(), db, http, "https://hongyuhub.com", "", "", 0L);
    var items = client.fetchPublicCatalog(true);

    assertThat(items).hasSize(1);
    verify(http, times(2)).send(any(HttpRequest.class), any(HttpResponse.BodyHandler.class));
  }

  @Test
  @SuppressWarnings("unchecked")
  void failsAfterOneRetryWhenTimeoutPersists() throws Exception {
    HttpClient http = mock(HttpClient.class);
    SupplierMapper db = mock(SupplierMapper.class);
    when(http.send(any(HttpRequest.class), any(HttpResponse.BodyHandler.class)))
      .thenThrow(new HttpTimeoutException("timeout 1"))
      .thenThrow(new HttpTimeoutException("timeout 2"));

    var client = new HongyuClient(new ObjectMapper(), db, http, "https://hongyuhub.com", "", "", 0L);

    assertThatThrownBy(() -> client.fetchPublicCatalog(true))
      .isInstanceOf(SupplierFetchException.class)
      .hasMessageContaining("HttpTimeoutException");
    verify(http, times(2)).send(any(HttpRequest.class), any(HttpResponse.BodyHandler.class));
  }

  @Test
  @SuppressWarnings("unchecked")
  void doesNotRetryOnNon2xxHttpStatus() throws Exception {
    HttpClient http = mock(HttpClient.class);
    SupplierMapper db = mock(SupplierMapper.class);
    var errorResponse = mockResponse(503, "Service Unavailable");
    when(http.send(any(HttpRequest.class), any(HttpResponse.BodyHandler.class)))
      .thenReturn(errorResponse);

    var client = new HongyuClient(new ObjectMapper(), db, http, "https://hongyuhub.com", "", "", 0L);

    assertThatThrownBy(() -> client.fetchPublicCatalog(true))
      .isInstanceOf(SupplierFetchException.class)
      .hasMessageContaining("HTTP 503");
    verify(http, times(1)).send(any(HttpRequest.class), any(HttpResponse.BodyHandler.class));
  }

  @Test
  @SuppressWarnings("unchecked")
  void doesNotRetryOnApiBusinessErrorCode() throws Exception {
    HttpClient http = mock(HttpClient.class);
    SupplierMapper db = mock(SupplierMapper.class);
    var errorResponse = mockResponse(200, "{\"code\": 500, \"data\": []}");
    when(http.send(any(HttpRequest.class), any(HttpResponse.BodyHandler.class)))
      .thenReturn(errorResponse);

    var client = new HongyuClient(new ObjectMapper(), db, http, "https://hongyuhub.com", "", "", 0L);

    assertThatThrownBy(() -> client.fetchPublicCatalog(true))
      .isInstanceOf(SupplierFetchException.class)
      .hasMessageContaining("code=500");
    verify(http, times(1)).send(any(HttpRequest.class), any(HttpResponse.BodyHandler.class));
  }
}

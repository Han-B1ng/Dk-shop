package com.hanb1ng.shop.product;

import static com.hanb1ng.shop.product.Models.*;
import static org.assertj.core.api.Assertions.assertThat;

import java.math.BigDecimal;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.annotation.Transactional;

@SpringBootTest(
  properties = "spring.datasource.url=jdbc:postgresql://localhost:${SHOP_DB_PORT:15432}/shop_test"
)
@Transactional
class PostgresTest {

  @Autowired
  JdbcTemplate sql;

  @Autowired
  Catalog catalog;

  @Autowired
  CatalogMapper mapper;

  @Test
  void schemaAndJsonRoundTrip() {
    assertThat(sql.queryForObject("show server_version_num", Integer.class)).isBetween(170000, 179999);
    assertThat(
      sql.queryForObject(
        """
        select format_type(atttypid, atttypmod) from pg_attribute
        where attrelid = 'product_skus'::regclass and attname = 'price'
        """,
        String.class
      )
    ).isEqualTo("numeric(12,2)");
    sql.update(
      """
      update products set extra_config=jsonb_build_object('test',true)
      where slug='agent'
      """
    );
    sql.update(
      """
      insert into api_logs(operation,status_code,details)
      select 'test',200,extra_config from products where slug='agent'
      """
    );
    assertThat(
      sql.queryForObject(
        """
        select count(*) from api_logs where operation='test' and details @> '{"test":true}'::jsonb
        """,
        Integer.class
      )
    ).isOne();
  }

  @Test
  void returningSearchAndFavoriteUpsert() {
    sql.update("insert into users(username,password_hash) values ('pgtest','unused')");
    var price = new BigDecimal("9999999999.99");
    var input = new ProductInput(
      2L,
      "pg-test",
      "MixedCase",
      "测试",
      null,
      null,
      null,
      "",
      Source.SELF,
      Pricing.FIXED,
      Delivery.DOWNLOAD,
      Status.PUBLISHED,
      List.of(new Sku("标准", price, 1)),
      List.of("https://example.org/example.png"),
      false,
      List.of(),
      List.of(),
      100,
      FulfillmentTag.ACCOUNT,
      null,
      null,
      null,
      false
    );
    var saved = catalog.save(null, input);
    assertThat(saved.skus()).isEqualTo(input.skus());
    assertThat(saved.images()).isEqualTo(input.images());
    assertThat(saved.purchasable()).isTrue();
    assertThat(saved.unavailableReason()).isNull();
    mapper.favorite("pgtest", saved.id());
    mapper.favorite("pgtest", saved.id());
    var page = catalog.list(
      false,
      "pgtest",
      true,
      "tools",
      "mixedcase",
      Delivery.DOWNLOAD,
      null,
      false,
      false,
      false,
      Sort.price_asc,
      1,
      10
    );
    assertThat(page.total()).isOne();
    assertThat(page.items().getFirst().favorite()).isTrue();
    mapper.unfavorite("pgtest", saved.id());
    assertThat(catalog.one("pg-test", "pgtest", false).favorite()).isFalse();
  }
}

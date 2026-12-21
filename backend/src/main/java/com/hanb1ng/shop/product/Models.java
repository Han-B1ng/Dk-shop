package com.hanb1ng.shop.product;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;

public class Models {

  static final String SLUG = "[a-z0-9]+(-[a-z0-9]+)*";
  static final String IMAGE = "https://[^\\s]+";

  public enum Source {
    SELF,
    SUPPLIER,
  }

  public enum Pricing {
    FIXED,
    COST_PLUS,
    CUSTOM,
    FREE,
  }

  public enum Delivery {
    MANUAL,
    CONTACT,
    DOWNLOAD,
    LICENSE_KEY,
    API,
  }

  public enum Status {
    DRAFT,
    PUBLISHED,
    UNPUBLISHED,
  }

  public enum FulfillmentTag {
    RECHARGE,
    ACCOUNT,
    CODE_VERIFY,
    CUSTOM,
  }

  public enum Sort {
    priority,
    latest,
    price_asc,
    price_desc,
  }

  @Schema(requiredProperties = { "id", "name", "slug", "sortOrder" })
  public record Category(
    long id,
    String name,
    String slug,
    int sortOrder,
    @Schema(nullable = true) String subtitle
  ) {}

  public record CategoryInput(
    @NotBlank @Size(max = 80) String name,
    @NotBlank @Pattern(regexp = SLUG) @Size(max = 120) String slug,
    @Min(0) @Max(99999) Integer sortOrder,
    @Size(max = 160) String subtitle
  ) {}

  public record Site(
    @NotBlank @Size(max = 80) String name,
    @NotNull @Size(max = 512) String announcement,
    @NotBlank @Size(max = 255) @Pattern(regexp = "https://t[.]me/[a-zA-Z0-9_]+") String telegram,
    @NotBlank @Size(max = 255) @Pattern(regexp = IMAGE) String homepage,
    @NotNull @Size(max = 80) String wechat,
    @NotNull @Email @Size(max = 255) String email
  ) {}

  public record Sku(
    @NotBlank @Size(max = 100) String name,
    @NotNull @DecimalMin("0") @Digits(integer = 10, fraction = 2) BigDecimal price,
    @NotNull @Min(0) Integer stock
  ) {}

  @Schema(requiredProperties = { "label", "value" })
  public record Attribute(
    @NotBlank @Size(max = 60) String label,
    @NotBlank @Size(max = 120) String value
  ) {}

  @Schema(requiredProperties = { "key", "label", "type", "required", "options" })
  public record FormField(
    @NotBlank @Pattern(regexp = "[a-zA-Z0-9_]{1,40}") String key,
    @NotBlank @Size(max = 60) String label,
    @NotBlank @Pattern(regexp = "text|email|textarea|select") String type,
    @Schema(nullable = true) @Size(max = 120) String placeholder,
    boolean required,
    List<@NotBlank @Size(max = 80) String> options
  ) {
    public FormField {
      options = options == null ? List.of() : List.copyOf(options);
    }
  }

  @Schema(requiredProperties = { "slug", "title", "fulfillmentTag", "purchasable" })
  public record SeriesVariantPreview(
    String slug,
    String title,
    @Schema(nullable = true) String variantLabel,
    FulfillmentTag fulfillmentTag,
    @Schema(nullable = true) BigDecimal minPrice,
    boolean purchasable
  ) {}

  @Schema(requiredProperties = { "id", "slug", "title", "fulfillmentTag", "purchasable" })
  public record SiblingProduct(
    long id,
    String slug,
    String title,
    @Schema(nullable = true) String variantLabel,
    FulfillmentTag fulfillmentTag,
    @Schema(nullable = true) BigDecimal minPrice,
    boolean purchasable
  ) {}

  @Schema(
    requiredProperties = {
      "categoryId",
      "slug",
      "title",
      "summary",
      "description",
      "sourceType",
      "pricingType",
      "deliveryType",
      "status",
      "skus",
      "images",
    }
  )
  public record ProductInput(
    @Positive long categoryId,
    @NotBlank @Pattern(regexp = SLUG) @Size(max = 120) String slug,
    @NotBlank @Size(max = 120) String title,
    @NotBlank @Size(max = 255) String summary,
    @Size(max = 32) String iconText,
    @Pattern(regexp = IMAGE) @Size(max = 512) String coverImage,
    @Size(max = 255) String deliveryNote,
    @NotNull @Size(max = 10000) String description,
    @NotNull Source sourceType,
    @NotNull Pricing pricingType,
    @NotNull Delivery deliveryType,
    @NotNull Status status,
    @NotNull @Size(max = 50) List<@NotNull @Valid Sku> skus,
    @NotNull @Size(max = 20) List<@NotBlank @Size(max = 512) @Pattern(regexp = IMAGE) String> images,
    Boolean featured,
    @Size(max = 20) List<@NotNull @Valid Attribute> attributes,
    @Size(max = 20) List<@NotNull @Valid FormField> formFields,
    @Min(0) @Max(99999) Integer sortOrder,
    FulfillmentTag fulfillmentTag,
    @Size(max = 80) String groupKey,
    @Size(max = 120) String groupTitle,
    @Size(max = 120) String variantLabel,
    Boolean taxonomyLocked
  ) {}

  record Row(
    long id,
    long categoryId,
    String slug,
    String title,
    String summary,
    String iconText,
    String coverImage,
    String deliveryNote,
    String description,
    String extraConfig,
    Source sourceType,
    Pricing pricingType,
    Delivery deliveryType,
    Status status,
    boolean featured,
    int sortOrder,
    FulfillmentTag fulfillmentTag,
    String groupKey,
    String groupTitle,
    String variantLabel,
    boolean taxonomyLocked,
    Instant priceSyncedAt,
    boolean favorite
  ) {}

  @Schema(
    requiredProperties = {
      "id",
      "categoryId",
      "slug",
      "title",
      "summary",
      "description",
      "sourceType",
      "pricingType",
      "deliveryType",
      "status",
      "skus",
      "images",
      "favorite",
      "featured",
      "attributes",
      "formFields",
      "priceSyncedAt",
      "purchasable",
      "unavailableReason",
      "sortOrder",
      "fulfillmentTag",
      "taxonomyLocked",
      "seriesCount",
      "seriesVariants",
      "siblings",
    }
  )
  public record ProductView(
    long id,
    long categoryId,
    String slug,
    String title,
    String summary,
    @Schema(nullable = true) String iconText,
    @Schema(nullable = true) String coverImage,
    @Schema(nullable = true) String deliveryNote,
    String description,
    Source sourceType,
    Pricing pricingType,
    Delivery deliveryType,
    Status status,
    List<Sku> skus,
    List<String> images,
    boolean favorite,
    boolean featured,
    List<Attribute> attributes,
    List<FormField> formFields,
    @Schema(nullable = true) Instant priceSyncedAt,
    @Schema(requiredMode = Schema.RequiredMode.REQUIRED) boolean purchasable,
    @Schema(nullable = true, requiredMode = Schema.RequiredMode.REQUIRED) String unavailableReason,
    int sortOrder,
    FulfillmentTag fulfillmentTag,
    @Schema(nullable = true) String groupKey,
    @Schema(nullable = true) String groupTitle,
    @Schema(nullable = true) String variantLabel,
    boolean taxonomyLocked,
    int seriesCount,
    @Schema(nullable = true) BigDecimal seriesMinPrice,
    @Schema(nullable = true) BigDecimal seriesMaxPrice,
    List<SeriesVariantPreview> seriesVariants,
    List<SiblingProduct> siblings
  ) {}

  @Schema(requiredProperties = { "items", "total", "page", "size" })
  public record Page(List<ProductView> items, long total, int page, int size) {}

  @Schema(requiredProperties = { "category", "totalProducts", "cardCount", "items" })
  public record Shelf(Category category, long totalProducts, long cardCount, List<ProductView> items) {}

  @Schema(requiredProperties = { "totalProducts", "totalCards", "shelves" })
  public record ShelvesResponse(long totalProducts, long totalCards, List<Shelf> shelves) {}
}

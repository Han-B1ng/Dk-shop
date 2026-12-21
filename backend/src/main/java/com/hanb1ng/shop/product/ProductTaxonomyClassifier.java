package com.hanb1ng.shop.product;

import java.util.Locale;
import java.util.regex.Pattern;

/**
 * Deterministic taxonomy classifier that maps supplier/self products onto the 6 primary
 * categories, secondary fulfillment tag, sort priority, and optional series group.
 * Never overrides records with taxonomy_locked = true.
 */
public final class ProductTaxonomyClassifier {

  public record TaxonomyResult(
    String categorySlug,
    String fulfillmentTag,
    int sortOrder,
    String groupKey,
    String groupTitle,
    String variantLabel
  ) {}

  private static final Pattern LEADING_EMOJI = Pattern.compile("^[\\p{So}\\p{Cs}\\s]+");
  private static final Pattern PREFIX_GMAIL = Pattern.compile(
    "^(gmail\\s*邮箱|gmail|谷歌邮箱|google\\s*邮箱)\\s*[·|/\\-—:：]?\\s*",
    Pattern.CASE_INSENSITIVE
  );

  private ProductTaxonomyClassifier() {}

  public static TaxonomyResult classify(
    String externalId,
    String sourceType,
    String pricingType,
    String rawTitle,
    String rawSummary,
    String tagsText
  ) {
    String title = rawTitle == null ? "" : rawTitle.trim();
    String summary = rawSummary == null ? "" : rawSummary.trim();
    String tags = tagsText == null ? "" : tagsText.trim();
    String combined = (title + " " + summary + " " + tags).toLowerCase(Locale.ROOT);
    String titleLower = title.toLowerCase(Locale.ROOT);

    boolean isSelf = "SELF".equalsIgnoreCase(sourceType) || "CUSTOM".equalsIgnoreCase(pricingType);
    if (isSelf) {
      return new TaxonomyResult("services", "CUSTOM", 100, null, null, null);
    }

    String fulfillmentTag = detectFulfillmentTag(titleLower, combined);
    String categorySlug = detectCategorySlug(titleLower, combined);
    int sortOrder = 100;
    String groupKey = null;
    String groupTitle = null;
    String variantLabel = null;

    boolean isMailbox =
      titleLower.contains("gmail") ||
      titleLower.contains("谷歌邮箱") ||
      titleLower.contains("谷歌随机地区邮箱") ||
      titleLower.contains("个人邮箱") ||
      titleLower.contains("专属邮箱") ||
      titleLower.contains("普邮");
    boolean isVerifySms =
      titleLower.contains("接码") &&
      !titleLower.contains("普通谷歌邮箱") &&
      !titleLower.contains("普邮");

    if (isVerifySms) {
      categorySlug = "accounts";
      fulfillmentTag = "CODE_VERIFY";
      groupKey = "verify-sms";
      groupTitle = "海外实卡接码与验证系列";
      variantLabel = cleanVariant(title, "实卡接码");
      sortOrder = titleLower.contains("codex") ? 20 : 10;
    } else if (isMailbox) {
      categorySlug = "accounts";
      groupKey = "gmail-mailboxes";
      groupTitle = "Gmail 精选谷歌邮箱系列";
      variantLabel = cleanGmailVariant(title);
      sortOrder = gmailSortOrder(titleLower);
    } else if (
      (titleLower.contains("chatgpt") || titleLower.contains("gpt") || titleLower.contains("openai")) &&
      !titleLower.contains("专属邮箱") &&
      !titleLower.contains("codex")
    ) {
      boolean isTopup =
        titleLower.contains("100美刀") ||
        titleLower.contains("100 美刀") ||
        titleLower.contains("200美刀") ||
        titleLower.contains("200 美刀") ||
        titleLower.contains("500美刀") ||
        titleLower.contains("500 美刀") ||
        titleLower.contains("100刀") ||
        titleLower.contains("200刀") ||
        titleLower.contains("500刀") ||
        titleLower.contains("5x") ||
        titleLower.contains("50x");
      if (isTopup) {
        groupKey = "chatgpt-pro-topup";
        groupTitle = "ChatGPT 官方大额直充 ($100–$500)";
        variantLabel = cleanChatGptTopupVariant(title, titleLower);
        if (titleLower.contains("100")) sortOrder = 110;
        else if (titleLower.contains("200")) sortOrder = 120;
        else if (titleLower.contains("500")) sortOrder = 130;
        else sortOrder = 140;
      } else if (
        titleLower.contains("plus") ||
        titleLower.contains(" go ") ||
        titleLower.contains("gpt go") ||
        titleLower.contains("年plus")
      ) {
        groupKey = "chatgpt-plus-family";
        groupTitle = "ChatGPT Plus / Go 会员系列";
        variantLabel = cleanChatGptPlusVariant(title, titleLower);
        if ("51".equals(externalId)) {
          sortOrder = 10;
          variantLabel = "Plus 官方直充 · 月卡";
        } else if (titleLower.contains("成品") && titleLower.contains("plus")) {
          sortOrder = 20;
        } else if (titleLower.contains("年")) {
          sortOrder = 30;
        } else if (titleLower.contains("go")) {
          sortOrder = 40;
        } else {
          sortOrder = 50;
        }
      }
    } else if (titleLower.contains("claude")) {
      categorySlug = "coding-ai";
      groupKey = "claude-family";
      groupTitle = "Claude Pro / Max 官方订阅系列";
      variantLabel = cleanClaudeVariant(title, titleLower);
      if ("46".equals(externalId)) {
        sortOrder = 10;
      } else if (titleLower.contains("max")) {
        sortOrder = 30;
      } else if (titleLower.contains("成品")) {
        sortOrder = 20;
      } else {
        sortOrder = 15;
      }
    } else if (
      (titleLower.contains("grok") && titleLower.contains("cursor")) ||
      (titleLower.contains("grok") && titleLower.contains("三合一")) ||
      (titleLower.contains("cursor") &&
        (titleLower.contains("三合一") ||
          titleLower.contains("plus") ||
          titleLower.contains("premium") ||
          titleLower.contains("super") ||
          titleLower.contains("ultra")))
    ) {
      categorySlug = "coding-ai";
      groupKey = "grok-cursor-bundle";
      groupTitle = "Grok · X · Cursor 三合一订阅";
      variantLabel = cleanGrokBundleVariant(title, titleLower);
      if (titleLower.contains("plus") || titleLower.contains("$8") || titleLower.contains("8 美刀") || titleLower.contains("8美刀")) sortOrder = 10;
      else if (titleLower.contains("premium") || titleLower.contains("$30") || titleLower.contains("30美刀") || titleLower.contains("30 美刀")) sortOrder = 20;
      else if (titleLower.contains("super") || titleLower.contains("$100") || titleLower.contains("100美刀") || titleLower.contains("100 美刀")) sortOrder = 30;
      else if (titleLower.contains("ultra") || titleLower.contains("$200") || titleLower.contains("200美刀") || titleLower.contains("200 美刀")) sortOrder = 40;
      else sortOrder = 50;
    } else if (
      (titleLower.contains("ultra") || titleLower.contains("ulrta")) &&
      (titleLower.contains("gemini") || titleLower.contains("反重力") || titleLower.contains("antigravity"))
    ) {
      categorySlug = "gemini";
      groupKey = "gemini-ultra-family";
      groupTitle = "Gemini Ultra 5x/20x 旗舰系列";
      variantLabel = cleanGeminiUltraVariant(title, titleLower);
      if (titleLower.contains("反重力") || titleLower.contains("企业")) sortOrder = 30;
      else if (titleLower.contains("成品")) sortOrder = 20;
      else sortOrder = 10;
    } else if (titleLower.contains("gemini") && titleLower.contains("pro")) {
      categorySlug = "gemini";
      groupKey = "gemini-pro-family";
      groupTitle = "Gemini Pro 官方订阅系列";
      variantLabel = cleanGeminiProVariant(title, titleLower);
      if ("513".equals(externalId)) sortOrder = 10;
      else if (titleLower.contains("成品")) sortOrder = 20;
      else sortOrder = 15;
    }

    if ("51".equals(externalId) && sortOrder > 10) sortOrder = 10;

    return new TaxonomyResult(categorySlug, fulfillmentTag, sortOrder, groupKey, groupTitle, variantLabel);
  }

  private static String detectCategorySlug(String titleLower, String combined) {
    if (
      titleLower.contains("gmail") ||
      titleLower.contains("谷歌邮箱") ||
      titleLower.contains("谷歌随机地区邮箱") ||
      titleLower.contains("个人邮箱") ||
      titleLower.contains("普邮") ||
      titleLower.contains("专属邮箱") ||
      titleLower.contains("接码")
    ) {
      return "accounts";
    }
    if (
      titleLower.contains("chatgpt") ||
      titleLower.contains("gpt") ||
      titleLower.contains("codex") ||
      titleLower.contains("openai")
    ) {
      return "openai";
    }
    if (
      titleLower.contains("claude") ||
      titleLower.contains("cursor") ||
      titleLower.contains("grok") ||
      titleLower.contains("muse")
    ) {
      return "coding-ai";
    }
    if (
      titleLower.contains("gemini") ||
      titleLower.contains("反重力") ||
      titleLower.contains("antigravity")
    ) {
      return "gemini";
    }
    if (
      combined.contains("kling") ||
      combined.contains("可灵") ||
      combined.contains("heygen") ||
      combined.contains("capcut") ||
      combined.contains("剪映") ||
      combined.contains("canva") ||
      combined.contains("youtube") ||
      combined.contains("office") ||
      combined.contains("microsoft")
    ) {
      return "creative-office";
    }
    return "creative-office";
  }

  private static String detectFulfillmentTag(String titleLower, String combined) {
    if (titleLower.contains("接码") || titleLower.contains("cdk") || titleLower.contains("卡密") || titleLower.contains("兑换码")) {
      return "CODE_VERIFY";
    }
    if (titleLower.contains("成品账号") || titleLower.contains("成品号")) {
      return "ACCOUNT";
    }
    for (String kw : new String[] {
      "直充",
      "代充",
      "官方充值",
      "代开通",
      "代开",
      "代扫码",
      "点数充值",
      "自助充值",
      "续费",
      "充值",
      "订阅到你账号",
    }) {
      if (combined.contains(kw)) {
        return "RECHARGE";
      }
    }
    return "ACCOUNT";
  }

  private static int gmailSortOrder(String lower) {
    if (lower.contains("2fa") && lower.contains("新号") && !lower.contains("无2fa")) return 10;
    if (lower.contains("无2fa")) return 20;
    if (lower.contains("3-7") || lower.contains("3~7") || lower.contains("几天")) return 30;
    if (lower.contains("2005") || lower.contains("2010") || lower.contains("2015") || lower.contains("十年")) return 40;
    if (lower.contains("高权重") || lower.contains("老号")) return 50;
    return 60;
  }

  private static String cleanGmailVariant(String title) {
    String stripped = LEADING_EMOJI.matcher(title).replaceFirst("").trim();
    stripped = PREFIX_GMAIL.matcher(stripped).replaceFirst("").trim();
    if (stripped.isEmpty()) stripped = title.trim();
    return truncate(stripped, 120);
  }

  private static String cleanChatGptPlusVariant(String title, String lower) {
    if (lower.contains("年") && lower.contains("plus")) return "Plus 年费 · 代充";
    if (lower.contains("go")) return "Go 直充 · 月卡";
    if (lower.contains("成品")) return "Plus 特惠成品 · 月卡";
    if (lower.contains("直充") || lower.contains("代充")) return "Plus 官方直充 · 月卡";
    return cleanVariant(title, "ChatGPT Plus");
  }

  private static String cleanChatGptTopupVariant(String title, String lower) {
    if (lower.contains("500") || lower.contains("50x")) return "50X · $500 官方直充";
    if (lower.contains("200")) return "$200 官方直充";
    if (lower.contains("100") || lower.contains("5x")) return "5X · $100 官方直充";
    return cleanVariant(title, "ChatGPT 大额直充");
  }

  private static String cleanClaudeVariant(String title, String lower) {
    if (lower.contains("max")) return "Max 5x/20x · 自动充值";
    if (lower.contains("成品")) return "Pro 稳定成品 · 月卡";
    if (lower.contains("直充") || lower.contains("代充")) return "Pro 官方直充 · 月卡";
    return cleanVariant(title, "Claude");
  }

  private static String cleanGrokBundleVariant(String title, String lower) {
    if (lower.contains("ultra") || lower.contains("$200") || lower.contains("200美刀") || lower.contains("200 美刀")) return "Ultra $200 · 月卡";
    if (lower.contains("super") || lower.contains("$100") || lower.contains("100美刀") || lower.contains("100 美刀")) return "Super $100 · 月卡";
    if (lower.contains("premium") || lower.contains("$30") || lower.contains("30美刀") || lower.contains("30 美刀")) return "Premium $30 · 月卡";
    if (lower.contains("plus") || lower.contains("$8") || lower.contains("8美刀") || lower.contains("8 美刀")) return "Plus $8 · 月卡";
    return cleanVariant(title, "Grok/Cursor");
  }

  private static String cleanGeminiProVariant(String title, String lower) {
    if (lower.contains("成品")) return "Pro 成品账号 · 月卡";
    if (lower.contains("代开") || lower.contains("直充") || lower.contains("代充")) return "Pro 官方代开 · 月卡";
    return cleanVariant(title, "Gemini Pro");
  }

  private static String cleanGeminiUltraVariant(String title, String lower) {
    if (lower.contains("反重力") || lower.contains("企业")) return "反重力 Ultra 企业 5x";
    if (lower.contains("成品")) return "Ultra 5x/20x 成品账号";
    if (lower.contains("代开") || lower.contains("直充") || lower.contains("代充")) return "Ultra 5x/20x 官方代开";
    return cleanVariant(title, "Gemini Ultra");
  }

  private static String cleanVariant(String title, String fallback) {
    String stripped = LEADING_EMOJI.matcher(title).replaceFirst("").trim();
    return stripped.isEmpty() ? fallback : truncate(stripped, 120);
  }

  private static String truncate(String s, int max) {
    return s.length() <= max ? s : s.substring(0, max);
  }
}

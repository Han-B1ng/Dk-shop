package com.hanb1ng.shop.supplier;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Cleans noisy supplier commodity names into concise storefront display titles while
 * preserving meaningful buyer caveats, warranties, and fulfillment notes.
 */
public final class SupplierTitleCleaner {

  public record CleanedTitle(String title, String note) {}

  private static final int MAX_TITLE_LEN = 120;
  private static final int MAX_NOTE_LEN = 180;

  private static final Pattern LEADING_EMOJI = Pattern.compile("^[\\p{So}\\p{Cs}\\s]+");
  private static final Pattern ANY_EMOJI = Pattern.compile("[\\p{So}\\p{Cs}]+");
  private static final Pattern NOISE_ITERATED = Pattern.compile("[以已]迭代\\s*[|｜/·—-]*");
  private static final Pattern DOUBLE_DASH_PREFIX = Pattern.compile("^([^\\-]{2,24})--\\s*(.+)$");
  private static final Pattern SQUARE_BRACKET_BLOCK = Pattern.compile("【([^】]*)】");
  private static final Pattern PAREN_BLOCK = Pattern.compile("[（(]([^）)]*)[）)]");
  private static final Pattern EMPTY_BRACKETS = Pattern.compile("【\\s*】|\\(\\s*\\)|（\\s*）|\\[\\s*\\]");

  private static final Pattern TYPO_ULTRA = Pattern.compile("(?i)ulrta");
  private static final Pattern TYPO_CHATGPT_CODEX = Pattern.compile("(?i)chatgpt\\s*的\\s*codex");
  private static final Pattern TYPO_YOUTUBE_PREMIUM = Pattern.compile("(?i)youtube\\s*premium");
  private static final Pattern TYPO_CLAUDE_PRO = Pattern.compile("(?i)claude\\s*pro");
  private static final Pattern TYPO_CLAUDE_MAX_NUM = Pattern.compile("(?i)claude\\s*max\\s*(?=\\d)");
  private static final Pattern TYPO_CLAUDE_MAX = Pattern.compile("(?i)\\bclaude\\s*max\\b");
  private static final Pattern WORD_CODEX = Pattern.compile("(?i)\\bcodex\\b");
  private static final Pattern PHRASE_ENTERPRISE_TEAM = Pattern.compile("(?i)企业\\s*team\\s*版");
  private static final Pattern WORD_TEAM = Pattern.compile("(?i)\\bteam\\b");
  private static final Pattern WORD_IOS = Pattern.compile("(?i)\\bios\\b");
  private static final Pattern WORD_CDK = Pattern.compile("(?i)\\bcdk\\b");
  private static final Pattern WORD_RT = Pattern.compile("(?i)\\brt\\b");

  private static final Pattern PHRASE_IOS_DIRECT_SUB = Pattern.compile("(?i)iOS\\s*渠道\\s*官方订阅到你账号");
  private static final Pattern PHRASE_DIRECT_SUB = Pattern.compile("官方订阅到你账号");
  private static final Pattern PHRASE_ONE_MONTH_ACCOUNT = Pattern.compile("(?:一个|1\\s*个)月\\s*成品账号");
  private static final Pattern PHRASE_GOOGLE_ANTI_RT_MAIL = Pattern.compile(
    "(?i)谷歌过了反重力接码和提出\\s*rt\\s*的普邮"
  );

  private static final Pattern MULT_X_CJK = Pattern.compile("(\\d+[xX])([\\u4e00-\\u9fff])");
  private static final Pattern PERCENT_CJK = Pattern.compile("(\\d+%)([\\u4e00-\\u9fff])");
  private static final Pattern CJK_NUMBER_PERCENT = Pattern.compile("([\\u4e00-\\u9fff])(\\d+%)");
  private static final Pattern CJK_NUMBER_SPACE_UNIT = Pattern.compile("([\\u4e00-\\u9fff])(\\d+\\s*分钟)");
  private static final Pattern NOTE_SCAN_PAIR = Pattern.compile("包二扫[，,、\\s]+三扫");

  private static final Set<String> PROMO_PREFIXES = Set.of(
    "超级低价",
    "超低价",
    "特价",
    "低价",
    "限时特惠",
    "特惠",
    "清仓",
    "秒杀",
    "促销",
    "福利"
  );

  private static final Set<String> STRUCTURAL_SPECS = Set.of(
    "官方直充",
    "官方代充",
    "官方代开",
    "官方代开通",
    "成品账号",
    "成品号",
    "月卡",
    "季卡",
    "年卡",
    "周卡",
    "日卡",
    "年费"
  );

  private SupplierTitleCleaner() {}

  public static CleanedTitle clean(String rawTitle) {
    if (rawTitle == null || rawTitle.isBlank()) {
      return new CleanedTitle("", "");
    }

    String working = LEADING_EMOJI.matcher(rawTitle.trim()).replaceFirst("").trim();
    working = ANY_EMOJI.matcher(working).replaceAll(" ");
    working = NOISE_ITERATED.matcher(working).replaceAll(" ").trim();

    List<String> notes = new ArrayList<>();
    boolean promoTier = false;

    // 1. Extract leading "<prefix>--<body>" supplier prefix
    Matcher dashMatcher = DOUBLE_DASH_PREFIX.matcher(working);
    if (dashMatcher.matches()) {
      String prefix = normalizeTextSpacing(dashMatcher.group(1));
      String body = dashMatcher.group(2).trim();
      if (!body.isEmpty()) {
        if (isPromoPrefix(prefix)) {
          promoTier = true;
        } else if (!prefix.isEmpty() && !isDiscardableHype(prefix)) {
          notes.add(normalizeNoteSegment(prefix));
        }
        working = body;
      }
    }

    // 2. Process 【...】 bracketed blocks: promote structural specs, drop sales/hype, keep useful notes
    List<String> promotedSpecs = new ArrayList<>();
    Matcher squareMatcher = SQUARE_BRACKET_BLOCK.matcher(working);
    StringBuilder afterSquare = new StringBuilder();
    while (squareMatcher.find()) {
      String inner = squareMatcher.group(1);
      String[] segments = inner.split("[|｜]");
      for (String rawSeg : segments) {
        String seg = normalizeTextSpacing(rawSeg);
        if (seg.isEmpty() || isDiscardableSalesOrHype(seg)) {
          continue;
        }
        if (STRUCTURAL_SPECS.contains(seg)) {
          promotedSpecs.add(seg);
        } else {
          notes.add(normalizeNoteSegment(seg));
        }
      }
      squareMatcher.appendReplacement(afterSquare, " ");
    }
    squareMatcher.appendTail(afterSquare);
    working = afterSquare.toString().trim();

    if (!promotedSpecs.isEmpty()) {
      String joinedSpecs = joinPromotedSpecs(promotedSpecs, working);
      if (!joinedSpecs.isEmpty()) {
        working = working + " " + joinedSpecs;
      }
    }

    // 3. Extract advisory/disclaimer parenthetical blocks （...） / (...)
    Matcher parenMatcher = PAREN_BLOCK.matcher(working);
    StringBuilder afterParen = new StringBuilder();
    while (parenMatcher.find()) {
      String inner = normalizeTextSpacing(parenMatcher.group(1));
      if (inner.isEmpty() || isDiscardableSalesOrHype(inner)) {
        parenMatcher.appendReplacement(afterParen, " ");
      } else if (isAdvisoryNote(inner)) {
        notes.add(normalizeNoteSegment(inner));
        parenMatcher.appendReplacement(afterParen, " ");
      } else {
        parenMatcher.appendReplacement(afterParen, Matcher.quoteReplacement(parenMatcher.group(0)));
      }
    }
    parenMatcher.appendTail(afterParen);
    working = afterParen.toString().trim();

    // 4. Normalize typos, brand casing, and verbose supplier phrasing
    working = EMPTY_BRACKETS.matcher(working).replaceAll(" ");
    working = TYPO_ULTRA.matcher(working).replaceAll("Ultra");
    working = TYPO_CHATGPT_CODEX.matcher(working).replaceAll("ChatGPT Codex");
    working = TYPO_YOUTUBE_PREMIUM.matcher(working).replaceAll("YouTube Premium");
    working = TYPO_CLAUDE_PRO.matcher(working).replaceAll("Claude Pro");
    working = TYPO_CLAUDE_MAX_NUM.matcher(working).replaceAll("Claude Max ");
    working = TYPO_CLAUDE_MAX.matcher(working).replaceAll("Claude Max");
    working = WORD_CODEX.matcher(working).replaceAll("Codex");
    working = PHRASE_ENTERPRISE_TEAM.matcher(working).replaceAll("企业 Team 版");
    working = WORD_TEAM.matcher(working).replaceAll("Team");
    working = WORD_IOS.matcher(working).replaceAll("iOS");
    working = WORD_CDK.matcher(working).replaceAll("CDK");

    working = PHRASE_IOS_DIRECT_SUB.matcher(working).replaceAll("官方直充（iOS 渠道）");
    working = PHRASE_DIRECT_SUB.matcher(working).replaceAll("官方直充");
    working = PHRASE_ONE_MONTH_ACCOUNT.matcher(working).replaceAll("成品账号 · 月卡");
    working = PHRASE_GOOGLE_ANTI_RT_MAIL.matcher(working).replaceAll("谷歌普邮（已过反重力接码 / RT）");
    working = WORD_RT.matcher(working).replaceAll("RT");

    working = MULT_X_CJK.matcher(working).replaceAll("$1 $2");
    working = working
      .replaceAll("^[\\s/·|｜—-]+", "")
      .replaceAll("[\\s/·|｜—-]+$", "")
      .replaceAll("\\s{2,}", " ")
      .trim();

    if (promoTier && !working.contains("特惠") && !working.contains("低价")) {
      working = working + "（特惠版）";
    }

    if (working.isEmpty()) {
      working = rawTitle.trim();
    }

    String cleanNote = dedupeAndJoinNotes(notes);
    return new CleanedTitle(truncate(working, MAX_TITLE_LEN), truncate(cleanNote, MAX_NOTE_LEN));
  }

  private static boolean isPromoPrefix(String prefix) {
    if (prefix.isEmpty()) return false;
    for (String p : PROMO_PREFIXES) {
      if (prefix.equals(p) || prefix.contains(p)) {
        return true;
      }
    }
    return false;
  }

  private static boolean isDiscardableSalesOrHype(String seg) {
    if (
      seg.contains("嫌贵的话买") ||
      seg.contains("嫌贵") ||
      seg.contains("买工作室") ||
      seg.contains("点击购买") ||
      seg.contains("看店里")
    ) {
      return true;
    }
    return isDiscardableHype(seg);
  }

  private static boolean isDiscardableHype(String seg) {
    return (
      seg.contains("！") ||
      seg.contains("!") ||
      seg.contains("真实付费开通") ||
      seg.contains("保证正规充值") ||
      seg.contains("全网最低")
    );
  }

  private static boolean isAdvisoryNote(String inner) {
    return (
      inner.length() > 10 ||
      inner.contains("包") ||
      inner.contains("无售后") ||
      inner.contains("不退") ||
      inner.contains("不保证") ||
      inner.contains("选对") ||
      inner.contains("来码") ||
      inner.contains("慎拍") ||
      inner.contains("介意") ||
      inner.contains("注意") ||
      inner.contains("仅限") ||
      inner.contains("仅下单") ||
      inner.contains("首登") ||
      inner.contains("质保") ||
      inner.contains("售后") ||
      inner.contains("风控") ||
      inner.contains("需要") ||
      inner.contains("自行")
    );
  }

  private static String joinPromotedSpecs(List<String> specs, String baseTitle) {
    StringBuilder out = new StringBuilder();
    for (String spec : specs) {
      if (baseTitle.contains(spec) || out.indexOf(spec) >= 0) continue;
      if (!out.isEmpty() && !(out.toString().endsWith("充") && spec.endsWith("卡"))) {
        out.append(" ");
      }
      out.append(spec);
    }
    return out.toString().trim();
  }

  private static String normalizeNoteSegment(String seg) {
    String s = normalizeTextSpacing(seg);
    s = WORD_CDK.matcher(s).replaceAll("CDK");
    s = WORD_IOS.matcher(s).replaceAll("iOS");
    s = WORD_RT.matcher(s).replaceAll("RT");
    s = s.replaceAll("(?i)CDK\\s*([\\u4e00-\\u9fff])", "CDK $1");
    s = CJK_NUMBER_PERCENT.matcher(s).replaceAll("$1 $2");
    s = PERCENT_CJK.matcher(s).replaceAll("$1 $2");
    s = CJK_NUMBER_SPACE_UNIT.matcher(s).replaceAll("$1 $2");
    s = NOTE_SCAN_PAIR.matcher(s).replaceAll("包二扫/三扫");
    return s.replaceAll("\\s{2,}", " ").trim();
  }

  private static String normalizeTextSpacing(String s) {
    if (s == null) return "";
    return s.replaceAll("\\s{2,}", " ").trim();
  }

  private static String dedupeAndJoinNotes(List<String> notes) {
    if (notes.isEmpty()) return "";
    Set<String> unique = new LinkedHashSet<>();
    for (String n : notes) {
      if (n != null && !n.isBlank()) {
        unique.add(n.trim());
      }
    }
    return String.join("；", unique);
  }

  private static String truncate(String s, int max) {
    if (s == null) return "";
    return s.length() <= max ? s : s.substring(0, max).replaceAll("[\\s·|/｜—;；-]+$", "");
  }
}

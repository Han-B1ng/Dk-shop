package com.hanb1ng.shop.finance;

import static com.hanb1ng.shop.finance.FinanceModels.*;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.security.SecureRandom;
import java.time.LocalDate;
import java.time.YearMonth;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.util.*;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;

@Service
public class FinanceService {

  private static final ZoneId ZONE = ZoneId.of("Asia/Shanghai");
  private static final DateTimeFormatter COMPACT_DATE = DateTimeFormatter.ofPattern("yyyyMMdd");
  private static final DateTimeFormatter YEAR_MONTH_FMT = DateTimeFormatter.ofPattern("yyyy-MM");
  private static final char[] ALPHANUM = "ABCDEFGHJKLMNPQRSTUVWXYZ23456789".toCharArray();
  private static final SecureRandom RANDOM = new SecureRandom();
  private static final BigDecimal ZERO = BigDecimal.ZERO.setScale(2, RoundingMode.HALF_UP);
  private static final BigDecimal HUNDRED = BigDecimal.valueOf(100);

  private final FinanceMapper db;

  FinanceService(FinanceMapper db) {
    this.db = db;
  }

  public FinancePeriodTotals currentMonthTotals() {
    YearMonth ym = YearMonth.now(ZONE);
    return toTotals(db.aggregatePeriod(ym.atDay(1), ym.atEndOfMonth()));
  }

  public FinanceSummary summary(int requestedMonths) {
    int months = Math.max(1, Math.min(requestedMonths, 24));
    YearMonth nowYm = YearMonth.now(ZONE);
    FinancePeriodTotals currentMonth = toTotals(db.aggregatePeriod(nowYm.atDay(1), nowYm.atEndOfMonth()));
    FinancePeriodTotals allTime = toTotals(db.aggregatePeriod(null, null));

    YearMonth startYm = nowYm.minusMonths(months - 1L);
    Map<String, FinanceMapper.MonthAggRow> byMonth = new HashMap<>();
    for (var row : db.aggregateMonthly(startYm.atDay(1))) {
      byMonth.put(row.month(), row);
    }

    List<MonthlyFinanceRow> monthlyReport = new ArrayList<>(months);
    for (int i = 0; i < months; i++) {
      YearMonth ym = nowYm.minusMonths(i);
      String key = ym.format(YEAR_MONTH_FMT);
      var row = byMonth.get(key);
      if (row == null) {
        monthlyReport.add(new MonthlyFinanceRow(key, 0, ZERO, ZERO, ZERO, ZERO, ZERO, ZERO, ZERO));
      } else {
        BigDecimal rev = scale2(row.revenue());
        BigDecimal net = scale2(row.netProfit());
        monthlyReport.add(
          new MonthlyFinanceRow(
            key,
            row.orderCount(),
            rev,
            scale2(row.cost()),
            scale2(row.fee()),
            scale2(row.refund()),
            scale2(row.expense()),
            net,
            marginRate(rev, net)
          )
        );
      }
    }

    List<CategoryFinanceRow> byCategory = db
      .aggregateByCategory()
      .stream()
      .map(r -> new CategoryFinanceRow(r.category(), r.cnt(), scale2(r.revenue()), scale2(r.netProfit())))
      .toList();

    return new FinanceSummary(currentMonth, allTime, monthlyReport, byCategory);
  }

  public FinanceRecordPage listRecords(
    String month,
    RecordType type,
    FinanceCategory category,
    String q,
    int page,
    int size
  ) {
    LocalDate fromDate = null;
    LocalDate toDate = null;
    if (month != null && !month.isBlank()) {
      try {
        YearMonth ym = YearMonth.parse(month.trim(), YEAR_MONTH_FMT);
        fromDate = ym.atDay(1);
        toDate = ym.atEndOfMonth();
      } catch (DateTimeParseException e) {
        throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "月份格式须为 YYYY-MM");
      }
    }
    int safePage = Math.max(1, page);
    int safeSize = Math.max(1, Math.min(size, 100));
    int offset = (safePage - 1) * safeSize;
    String query = q == null ? null : q.trim();

    long total = db.countRecords(fromDate, toDate, type, category, query);
    List<FinanceRecordView> items = db
      .listRecords(fromDate, toDate, type, category, query, safeSize, offset)
      .stream()
      .map(this::toView)
      .toList();
    return new FinanceRecordPage(items, total, safePage, safeSize);
  }

  public FinanceRecordView create(FinanceRecordInput input) {
    BigDecimal rev = scale2(input.revenueAmount());
    BigDecimal cost = scale2(input.costAmount());
    BigDecimal fee = scale2(input.feeAmount());
    BigDecimal netProfit = calculateNetProfit(input.recordType(), rev, cost, fee);

    String title = input.title().trim();
    String slug = trimToNull(input.productSlug());
    String contact = trimToNull(input.customerContact());
    String note = trimToNull(input.note());

    for (int attempt = 0; attempt < 5; attempt++) {
      String recordNo = generateRecordNo(input.recordDate());
      try {
        var row = db.insertRecord(
          recordNo,
          input.recordDate(),
          input.recordType(),
          input.category(),
          title,
          slug,
          contact,
          rev,
          cost,
          fee,
          netProfit,
          input.paymentMethod(),
          note
        );
        return toView(row);
      } catch (DataIntegrityViolationException e) {
        if (attempt == 4) throw e;
      }
    }
    throw new ResponseStatusException(HttpStatus.INTERNAL_SERVER_ERROR, "生成记账单号失败");
  }

  public FinanceRecordView update(long id, FinanceRecordInput input) {
    var existing = db.findById(id);
    if (existing == null) {
      throw new ResponseStatusException(HttpStatus.NOT_FOUND, "记账记录不存在");
    }
    BigDecimal rev = scale2(input.revenueAmount());
    BigDecimal cost = scale2(input.costAmount());
    BigDecimal fee = scale2(input.feeAmount());
    BigDecimal netProfit = calculateNetProfit(input.recordType(), rev, cost, fee);

    db.updateRecord(
      id,
      input.recordDate(),
      input.recordType(),
      input.category(),
      input.title().trim(),
      trimToNull(input.productSlug()),
      trimToNull(input.customerContact()),
      rev,
      cost,
      fee,
      netProfit,
      input.paymentMethod(),
      trimToNull(input.note())
    );
    return toView(db.findById(id));
  }

  public void delete(long id) {
    int deleted = db.deleteRecord(id);
    if (deleted == 0) {
      throw new ResponseStatusException(HttpStatus.NOT_FOUND, "记账记录不存在");
    }
  }

  public List<FinanceProductPreset> productPresets() {
    return db
      .listPublishedProductPresets()
      .stream()
      .map(r ->
        new FinanceProductPreset(
          r.productId(),
          r.slug(),
          r.title(),
          mapProductCategory(r),
          r.displayPrice() == null ? null : scale2(r.displayPrice()),
          r.referenceCost() == null ? null : scale2(r.referenceCost())
        )
      )
      .toList();
  }

  static BigDecimal calculateNetProfit(
    RecordType type,
    BigDecimal revenue,
    BigDecimal cost,
    BigDecimal fee
  ) {
    return switch (type) {
      case SALE_INCOME -> revenue.subtract(cost).subtract(fee).setScale(2, RoundingMode.HALF_UP);
      case REFUND, EXPENSE -> revenue.add(cost).add(fee).negate().setScale(2, RoundingMode.HALF_UP);
    };
  }

  private static FinanceCategory mapProductCategory(FinanceMapper.ProductPresetRow r) {
    if ("SUPPLIER".equalsIgnoreCase(r.sourceType())) {
      if ("RECHARGE".equalsIgnoreCase(r.fulfillmentTag())) return FinanceCategory.RECHARGE;
      return FinanceCategory.AI_GOODS;
    }
    if ("CUSTOM".equalsIgnoreCase(r.pricingType()) || "MANUAL".equalsIgnoreCase(r.deliveryType())) {
      return FinanceCategory.CUSTOM_SERVICE;
    }
    return FinanceCategory.DIGITAL_SELF;
  }

  private FinancePeriodTotals toTotals(FinanceMapper.PeriodAggRow row) {
    if (row == null) {
      return new FinancePeriodTotals(0, ZERO, ZERO, ZERO, ZERO, ZERO, ZERO, ZERO);
    }
    BigDecimal rev = scale2(row.revenue());
    BigDecimal net = scale2(row.netProfit());
    return new FinancePeriodTotals(
      row.orderCount(),
      rev,
      scale2(row.cost()),
      scale2(row.fee()),
      scale2(row.refund()),
      scale2(row.expense()),
      net,
      marginRate(rev, net)
    );
  }

  private static BigDecimal marginRate(BigDecimal revenue, BigDecimal netProfit) {
    if (revenue == null || revenue.compareTo(BigDecimal.ZERO) <= 0) {
      return ZERO;
    }
    return netProfit.multiply(HUNDRED).divide(revenue, 2, RoundingMode.HALF_UP);
  }

  private static BigDecimal scale2(BigDecimal v) {
    return (v == null ? BigDecimal.ZERO : v).setScale(2, RoundingMode.HALF_UP);
  }

  private static String trimToNull(String s) {
    if (s == null) return null;
    String t = s.trim();
    return t.isEmpty() ? null : t;
  }

  private static String generateRecordNo(LocalDate date) {
    StringBuilder sb = new StringBuilder(17);
    sb.append("FIN-").append(date.format(COMPACT_DATE)).append('-');
    for (int i = 0; i < 4; i++) {
      sb.append(ALPHANUM[RANDOM.nextInt(ALPHANUM.length)]);
    }
    return sb.toString();
  }

  private FinanceRecordView toView(FinanceMapper.FinanceRecordRow r) {
    return new FinanceRecordView(
      r.id(),
      r.recordNo(),
      r.recordDate(),
      r.recordType(),
      r.category(),
      r.title(),
      r.productSlug(),
      r.customerContact(),
      scale2(r.revenueAmount()),
      scale2(r.costAmount()),
      scale2(r.feeAmount()),
      scale2(r.netProfit()),
      r.paymentMethod(),
      r.note(),
      r.createdAt(),
      r.updatedAt()
    );
  }
}

package com.hanb1ng.shop.finance;

import static com.hanb1ng.shop.finance.FinanceModels.*;

import jakarta.validation.Valid;
import java.util.List;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/v1/admin/finance")
public class FinanceAdminController {

  private final FinanceService finance;

  FinanceAdminController(FinanceService finance) {
    this.finance = finance;
  }

  @GetMapping("/summary")
  public FinanceSummary summary(@RequestParam(defaultValue = "6") int months) {
    return finance.summary(months);
  }

  @GetMapping("/records")
  public FinanceRecordPage records(
    @RequestParam(required = false) String month,
    @RequestParam(required = false) RecordType type,
    @RequestParam(required = false) FinanceCategory category,
    @RequestParam(required = false) String q,
    @RequestParam(defaultValue = "1") int page,
    @RequestParam(defaultValue = "20") int size
  ) {
    return finance.listRecords(month, type, category, q, page, size);
  }

  @PostMapping("/records")
  @ResponseStatus(HttpStatus.CREATED)
  public FinanceRecordView create(@Valid @RequestBody FinanceRecordInput input) {
    return finance.create(input);
  }

  @PutMapping("/records/{id}")
  public FinanceRecordView update(@PathVariable long id, @Valid @RequestBody FinanceRecordInput input) {
    return finance.update(id, input);
  }

  @DeleteMapping("/records/{id}")
  @ResponseStatus(HttpStatus.NO_CONTENT)
  public void delete(@PathVariable long id) {
    finance.delete(id);
  }

  @GetMapping("/product-presets")
  public List<FinanceProductPreset> productPresets() {
    return finance.productPresets();
  }
}

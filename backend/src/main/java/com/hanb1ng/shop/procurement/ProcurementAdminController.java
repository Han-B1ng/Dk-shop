package com.hanb1ng.shop.procurement;

import com.hanb1ng.shop.procurement.ProcurementModels.ProcurementConfigView;
import com.hanb1ng.shop.procurement.ProcurementModels.ProcurementOrderView;
import com.hanb1ng.shop.procurement.ProcurementModels.SupplierProductPolicyView;
import com.hanb1ng.shop.procurement.ProcurementModels.UpdateProductPolicyInput;
import jakarta.validation.Valid;
import java.util.List;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/v1/admin/procurement")
public class ProcurementAdminController {

  private final ProcurementService procurement;

  public ProcurementAdminController(ProcurementService procurement) {
    this.procurement = procurement;
  }

  @GetMapping("/config")
  public ProcurementConfigView config() {
    return procurement.getConfig();
  }

  @GetMapping("/products")
  public List<SupplierProductPolicyView> products() {
    return procurement.listProductPolicies();
  }

  @PutMapping("/products/{productId}")
  public List<SupplierProductPolicyView> updateProduct(
    @PathVariable long productId,
    @Valid @RequestBody UpdateProductPolicyInput input
  ) {
    return procurement.updateProductPolicy(productId, input);
  }

  @GetMapping("/orders")
  public List<ProcurementOrderView> orders() {
    return procurement.listProcurementOrders();
  }

  @PostMapping("/orders/{requestNo}/query")
  public ProcurementOrderView reconcile(@PathVariable String requestNo) {
    return procurement.reconcileByRequestNo(requestNo);
  }
}

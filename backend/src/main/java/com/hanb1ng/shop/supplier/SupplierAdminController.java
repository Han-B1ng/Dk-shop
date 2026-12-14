package com.hanb1ng.shop.supplier;

import com.hanb1ng.shop.supplier.SupplierSyncService.SupplierCatalogItem;
import com.hanb1ng.shop.supplier.SupplierSyncService.SupplierStatus;
import com.hanb1ng.shop.supplier.SupplierSyncService.SyncResult;
import java.util.List;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/v1/admin/supplier")
public class SupplierAdminController {

  private final SupplierSyncService syncService;

  public SupplierAdminController(SupplierSyncService syncService) {
    this.syncService = syncService;
  }

  @GetMapping("/status")
  public SupplierStatus status() {
    return syncService.status();
  }

  @GetMapping("/catalog")
  public List<SupplierCatalogItem> catalog() {
    return syncService.catalog();
  }

  @PostMapping("/sync")
  public SyncResult sync() {
    return syncService.sync(true);
  }
}

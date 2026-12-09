package com.apgift.inventory;

import com.apgift.catalog.integration.StockStatus;
import com.apgift.common.response.PageResponse;
import com.apgift.common.web.ApiPaths;
import com.apgift.inventory.purchase.PurchaseDtos.CancelRequest;
import com.apgift.inventory.purchase.PurchaseDtos.PurchaseDetail;
import com.apgift.inventory.purchase.PurchaseDtos.PurchaseRequest;
import com.apgift.inventory.purchase.PurchaseDtos.PurchaseRow;
import com.apgift.inventory.purchase.PurchaseDtos.PurchaseSummary;
import com.apgift.inventory.purchase.PurchaseDtos.ReceiptRequest;
import com.apgift.inventory.purchase.PurchaseService;
import com.apgift.inventory.purchase.ReceivingStatus;
import com.apgift.inventory.stock.InventoryAdminService;
import com.apgift.inventory.stock.InventoryDtos.AdjustmentRequest;
import com.apgift.inventory.stock.InventoryDtos.InventoryRow;
import com.apgift.inventory.stock.InventoryDtos.InventorySummary;
import com.apgift.inventory.stock.InventoryDtos.MovementRow;
import com.apgift.inventory.stock.InventoryDtos.SettingsRequest;
import com.apgift.inventory.supplier.SupplierDtos.SupplierDetail;
import com.apgift.inventory.supplier.SupplierDtos.SupplierRequest;
import com.apgift.inventory.supplier.SupplierDtos.SupplierRow;
import com.apgift.inventory.supplier.SupplierService;
import jakarta.validation.Valid;
import java.net.URI;
import java.time.LocalDate;
import java.util.List;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** Owner-only inventory, purchase and supplier endpoints (under /api/v1/admin, OWNER role required). */
@RestController
public class InventoryAdminController {

    private static final String INVENTORY = ApiPaths.ADMIN + "/inventory";
    private static final String PURCHASES = ApiPaths.ADMIN + "/purchases";
    private static final String SUPPLIERS = ApiPaths.ADMIN + "/suppliers";

    private final InventoryAdminService inventory;
    private final PurchaseService purchases;
    private final SupplierService suppliers;

    public InventoryAdminController(InventoryAdminService inventory, PurchaseService purchases,
            SupplierService suppliers) {
        this.inventory = inventory;
        this.purchases = purchases;
        this.suppliers = suppliers;
    }

    // ---------- inventory ----------

    @GetMapping(INVENTORY)
    public PageResponse<InventoryRow> inventory(@RequestParam(required = false) String q,
            @RequestParam(required = false) Long categoryId, @RequestParam(required = false) Long productId,
            @RequestParam(required = false) StockStatus status, @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size) {
        return inventory.list(new InventoryAdminService.Filter(limit(q), categoryId, productId, status), page, size);
    }

    @GetMapping(INVENTORY + "/summary")
    public InventorySummary inventorySummary() {
        return inventory.summary();
    }

    @GetMapping(INVENTORY + "/variants/{variantId}")
    public InventoryRow variant(@PathVariable long variantId) {
        return inventory.variant(variantId);
    }

    @GetMapping(INVENTORY + "/variants/{variantId}/movements")
    public PageResponse<MovementRow> movements(@PathVariable long variantId,
            @RequestParam(defaultValue = "0") int page, @RequestParam(defaultValue = "20") int size) {
        return inventory.movements(variantId, page, size);
    }

    @PatchMapping(INVENTORY + "/variants/{variantId}/settings")
    public InventoryRow settings(@PathVariable long variantId, @Valid @RequestBody SettingsRequest request) {
        return inventory.updateSettings(variantId, request);
    }

    @PostMapping(INVENTORY + "/adjustments")
    public ResponseEntity<InventoryRow> adjust(@Valid @RequestBody AdjustmentRequest request) {
        InventoryRow row = inventory.adjust(request);
        return ResponseEntity.created(URI.create(INVENTORY + "/variants/" + row.variantId() + "/movements")).body(row);
    }

    // ---------- purchases ----------

    @GetMapping(PURCHASES)
    public PageResponse<PurchaseRow> purchases(@RequestParam(required = false) String q,
            @RequestParam(required = false) Long supplierId, @RequestParam(required = false) ReceivingStatus status,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to,
            @RequestParam(defaultValue = "0") int page, @RequestParam(defaultValue = "20") int size) {
        return purchases.list(new PurchaseService.Filter(limit(q), supplierId, status, from, to), page, size);
    }

    @GetMapping(PURCHASES + "/summary")
    public PurchaseSummary purchaseSummary() {
        return purchases.summary();
    }

    @PostMapping(PURCHASES)
    public ResponseEntity<PurchaseDetail> createPurchase(@Valid @RequestBody PurchaseRequest request) {
        PurchaseDetail created = purchases.create(request);
        return ResponseEntity.created(URI.create(PURCHASES + "/" + created.id())).body(created);
    }

    @GetMapping(PURCHASES + "/{id}")
    public PurchaseDetail purchase(@PathVariable long id) {
        return purchases.get(id);
    }

    @PutMapping(PURCHASES + "/{id}")
    public PurchaseDetail updatePurchase(@PathVariable long id, @Valid @RequestBody PurchaseRequest request) {
        return purchases.update(id, request);
    }

    @PostMapping(PURCHASES + "/{id}/cancel")
    public PurchaseDetail cancelPurchase(@PathVariable long id, @Valid @RequestBody CancelRequest request) {
        return purchases.cancel(id, request);
    }

    @PostMapping(PURCHASES + "/{id}/receipts")
    public ResponseEntity<PurchaseDetail> receive(@PathVariable long id,
            @RequestHeader(name = "Idempotency-Key", required = false) String idempotencyKey,
            @Valid @RequestBody ReceiptRequest request) {
        PurchaseDetail detail = purchases.receive(id, request, idempotencyKey);
        return ResponseEntity.created(URI.create(PURCHASES + "/" + id)).body(detail);
    }

    // ---------- suppliers ----------

    @GetMapping(SUPPLIERS)
    public PageResponse<SupplierRow> suppliers(@RequestParam(required = false) String q,
            @RequestParam(required = false) String type, @RequestParam(required = false) Boolean active,
            @RequestParam(defaultValue = "0") int page, @RequestParam(defaultValue = "20") int size) {
        return suppliers.list(new SupplierService.Filter(limit(q), limit(type), active), page, size);
    }

    @GetMapping(SUPPLIERS + "/types")
    public List<String> supplierTypes() {
        return suppliers.types();
    }

    @PostMapping(SUPPLIERS)
    public ResponseEntity<SupplierDetail> createSupplier(@Valid @RequestBody SupplierRequest request) {
        SupplierDetail created = suppliers.create(request);
        return ResponseEntity.created(URI.create(SUPPLIERS + "/" + created.id())).body(created);
    }

    @GetMapping(SUPPLIERS + "/{id}")
    public SupplierDetail supplier(@PathVariable long id) {
        return suppliers.get(id);
    }

    @PutMapping(SUPPLIERS + "/{id}")
    public SupplierDetail updateSupplier(@PathVariable long id, @Valid @RequestBody SupplierRequest request) {
        return suppliers.update(id, request);
    }

    private static String limit(String q) {
        if (q == null || q.isBlank()) {
            return null;
        }
        String t = q.strip();
        return t.length() > 100 ? t.substring(0, 100) : t;
    }
}

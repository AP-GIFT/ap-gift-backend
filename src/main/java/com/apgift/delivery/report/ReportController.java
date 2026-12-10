package com.apgift.delivery.report;

import com.apgift.common.web.ApiPaths;
import com.apgift.delivery.report.ExportService.ExportFile;
import com.apgift.delivery.report.ExportService.ExportTypeView;
import com.apgift.delivery.report.ReportDtos.FinancialReport;
import com.apgift.delivery.report.ReportDtos.InventoryReport;
import com.apgift.delivery.report.ReportDtos.OrderProfitReport;
import com.apgift.delivery.report.ReportDtos.SalesReport;
import io.swagger.v3.oas.annotations.tags.Tag;
import java.time.LocalDate;
import java.util.List;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.CacheControl;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** A13 Reports and Analytics and A15 Data Export. Owner only (route rule plus OwnerGuard in the services). */
@RestController
@Tag(name = "Reports and exports (Module 8)")
public class ReportController {

    private static final String REPORTS = ApiPaths.ADMIN + "/reports";

    private final ReportService reports;
    private final ExportService exports;

    public ReportController(ReportService reports, ExportService exports) {
        this.reports = reports;
        this.exports = exports;
    }

    @GetMapping(REPORTS + "/sales")
    public SalesReport sales(@RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to) {
        return reports.sales(from, to);
    }

    @GetMapping(REPORTS + "/inventory")
    public InventoryReport inventory(
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to) {
        return reports.inventory(from, to);
    }

    @GetMapping(REPORTS + "/financial")
    public FinancialReport financial(
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to) {
        return reports.financial(from, to);
    }

    @GetMapping(REPORTS + "/order-profit")
    public OrderProfitReport orderProfit(
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to) {
        return reports.orderProfit(from, to);
    }

    @GetMapping(ApiPaths.ADMIN + "/exports")
    public List<ExportTypeView> exportTypes() {
        return exports.types();
    }

    @GetMapping(ApiPaths.ADMIN + "/exports/{type}")
    public ResponseEntity<byte[]> export(@PathVariable String type,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to) {
        ExportFile file = exports.export(type, from, to);
        return ResponseEntity.ok()
                .contentType(new MediaType("text", "csv", java.nio.charset.StandardCharsets.UTF_8))
                .header(HttpHeaders.CONTENT_DISPOSITION,
                        ContentDisposition.attachment().filename(file.filename()).build().toString())
                .header("X-Content-Type-Options", "nosniff")
                .header("X-Export-Rows", Integer.toString(file.rows()))
                .cacheControl(CacheControl.noStore())
                .body(file.content());
    }
}

package com.company.tai.reports.catalog;

import com.company.tai.common.dto.ApiResponse;
import lombok.RequiredArgsConstructor;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.bind.annotation.*;

import java.time.LocalDate;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

@RestController
@RequiredArgsConstructor
public class ReportCatalogController {

    private final ReportCatalogService reportService;
    private final SalesTargetService targetService;
    private final NamedParameterJdbcTemplate jdbc;

    // The reports this user may open.
    @GetMapping("/api/reports/catalog")
    @PreAuthorize("hasAuthority('REPORT_VIEW')")
    public ApiResponse<List<ReportDefinition>> catalog() {
        return ApiResponse.ok(ReportCatalog.ALL.stream().filter(d -> allowed(d.permission())).toList());
    }

    // Everything the filters offer, in one go.
    @GetMapping("/api/reports/catalog/options")
    @PreAuthorize("hasAuthority('REPORT_VIEW')")
    public ApiResponse<Map<String, Object>> options() {
        MapSqlParameterSource none = new MapSqlParameterSource();
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("branches", jdbc.queryForList("SELECT id, name FROM branches ORDER BY name", none));
        out.put("warehouses", jdbc.queryForList("SELECT id, name, branch_id AS \"branchId\" FROM warehouses ORDER BY name", none));
        out.put("customers", jdbc.queryForList("SELECT id, name FROM customers ORDER BY name", none));
        out.put("suppliers", jdbc.queryForList("SELECT id, name FROM suppliers ORDER BY name", none));
        out.put("categories", jdbc.queryForList("SELECT id, name FROM categories ORDER BY name", none));
        out.put("products", jdbc.queryForList("SELECT id, name, sku FROM products ORDER BY name", none));
        // Anyone who has made a sale, or who can.
        out.put("sellers", jdbc.queryForList("""
                SELECT DISTINCT u.id, u.full_name AS name FROM users u
                WHERE u.id IN (SELECT created_by FROM sales)
                   OR u.id IN (SELECT ur.user_id FROM user_roles ur JOIN role_permissions rp ON rp.role_id = ur.role_id
                               JOIN permissions p ON p.id = rp.permission_id WHERE p.code = 'SALE_CREATE' AND u.is_active)
                ORDER BY name""", none));
        out.put("accounts", jdbc.queryForList(
                "SELECT id, method, provider || ' · ' || account_number AS name FROM payment_accounts ORDER BY method, provider", none));
        return ApiResponse.ok(out);
    }

    @GetMapping("/api/reports/catalog/{key}")
    @PreAuthorize("hasAuthority('REPORT_VIEW')")
    public ApiResponse<ReportTableDto> run(
            @PathVariable String key,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to,
            @RequestParam(required = false) Long warehouseId,
            @RequestParam(required = false) Long branchId,
            @RequestParam(required = false) Long customerId,
            @RequestParam(required = false) Long sellerId,
            @RequestParam(required = false) Long productId,
            @RequestParam(required = false) Long categoryId,
            @RequestParam(required = false) Long supplierId,
            @RequestParam(required = false) String method,
            @RequestParam(required = false) Long accountId,
            @RequestParam(required = false) String paymentType,
            @RequestParam(required = false) String movementType,
            @RequestParam(required = false) String groupBy,
            @RequestParam(required = false) String source,
            @RequestParam(required = false) Integer year,
            @RequestParam(required = false) Boolean onlyLow,
            @RequestParam(required = false) String status) {
        ReportDefinition def = ReportCatalog.BY_KEY.get(key);
        if (def != null && !allowed(def.permission())) throw new AccessDeniedException("You can't open this report");
        return ApiResponse.ok(reportService.run(key, new ReportFilters(from, to, warehouseId, branchId, customerId, sellerId, productId,
                categoryId, supplierId, method, accountId, paymentType, movementType, groupBy, source, year, onlyLow, status)));
    }

    @GetMapping("/api/sales-targets")
    @PreAuthorize("hasAuthority('REPORT_VIEW')")
    public ApiResponse<List<SalesTargetService.TargetDto>> targets(@RequestParam int year) {
        return ApiResponse.ok(targetService.list(year));
    }

    @PutMapping("/api/sales-targets")
    @PreAuthorize("hasAuthority('TARGET_MANAGE')")
    public ApiResponse<List<SalesTargetService.TargetDto>> saveTargets(@RequestBody SalesTargetService.SaveTargetsRequest request) {
        return ApiResponse.ok("Targets saved", targetService.save(request));
    }

    private static boolean allowed(String permission) {
        Authentication auth = SecurityContextHolder.getContext().getAuthentication();
        return auth != null && auth.getAuthorities().stream().anyMatch(a -> a.getAuthority().equals(permission));
    }
}

package com.company.tai.dashboard.controller;

import com.company.tai.common.dto.ApiResponse;
import com.company.tai.dashboard.dto.*;
import com.company.tai.dashboard.service.DashboardOverviewService;
import com.company.tai.dashboard.service.DashboardService;
import lombok.RequiredArgsConstructor;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

import java.util.List;

@RestController
@RequestMapping("/api/dashboard")
@RequiredArgsConstructor
public class DashboardController {

    private final DashboardService dashboardService;
    private final DashboardOverviewService dashboardOverviewService;

    @GetMapping("/summary")
    public ApiResponse<DashboardSummaryDto> summary() {
        return ApiResponse.ok(dashboardService.summary());
    }

    // Financial chart — gated server-side, not just hidden in the frontend, same as the rest of
    // the app's revenue-sensitive endpoints (Reports, Accounting).
    @GetMapping("/sales-trend")
    @PreAuthorize("hasAuthority('REPORT_VIEW')")
    public ApiResponse<SalesTrendDto> salesTrend(@RequestParam(defaultValue = "30") int days) {
        return ApiResponse.ok(dashboardService.salesTrend(days));
    }

    // Revenue overview for the selected period (default: last 30 days) vs the period before it.
    @GetMapping("/overview")
    @PreAuthorize("hasAuthority('REPORT_VIEW')")
    public ApiResponse<DashboardOverviewDto> overview(@RequestParam(defaultValue = "30") int days) {
        if (days < 7 || days > 366) {
            throw new IllegalArgumentException("days must be between 7 and 366");
        }
        return ApiResponse.ok(dashboardOverviewService.overview(days));
    }

    // Sales today / this week / this month / this year, profit, stock and who owes what.
    @GetMapping("/position")
    @PreAuthorize("hasAuthority('REPORT_VIEW')")
    public ApiResponse<DashboardPositionDto> position() {
        return ApiResponse.ok(dashboardService.position());
    }

    // Low-stock list for everyone: knowing what's running out isn't financial information.
    @GetMapping("/low-stock")
    public ApiResponse<List<LowStockItemDto>> lowStock() {
        return ApiResponse.ok(dashboardService.lowStock());
    }

    @GetMapping("/top-products")
    public ApiResponse<List<TopProductDto>> topProducts(
            @RequestParam(defaultValue = "10") int limit,
            @RequestParam(defaultValue = "30") int period) {
        return ApiResponse.ok(dashboardService.topProducts(limit, period));
    }

    @GetMapping("/slow-moving")
    public ApiResponse<List<SlowMovingProductDto>> slowMoving(
            @RequestParam(defaultValue = "10") int limit,
            @RequestParam(defaultValue = "30") int period) {
        return ApiResponse.ok(dashboardService.slowMoving(limit, period));
    }

    @GetMapping("/recent-activity")
    public ApiResponse<List<RecentActivityDto>> recentActivity(@RequestParam(defaultValue = "15") int limit) {
        return ApiResponse.ok(dashboardService.recentActivity(limit));
    }
}

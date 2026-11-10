package com.company.tai.dashboard.dto;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;

// Sales overview for the dashboard: KPIs for the selected period compared with the period of
// the same length just before it, 12 months of history, and the breakdowns behind the charts.
// Revenue figures are VAT-inclusive (what customers were charged), matching invoices.
public record DashboardOverviewDto(
        int days,
        LocalDate startDate,
        LocalDate endDate,
        Kpi revenue,
        Kpi orders,
        Kpi customers,
        Kpi averageOrderValue,
        int newCustomers,
        // Most recent completed sale overall (any period) — lets the page say "nothing in the last
        // 30 days, your latest sale was on X" instead of showing a silent row of zeros.
        LocalDate lastSaleDate,
        List<MonthPoint> monthly,
        // One point per day of the period (empty days included) — KPI sparklines and the trend chart.
        List<DayPoint> daily,
        StatusCounts statusCounts,
        TopCustomer topCustomer,
        List<CategorySlice> salesByCategory,
        List<ProductRevenue> topProducts,
        List<RecentSale> recentSales
) {
    // changePercent is null when there's nothing to compare against (previous period was zero).
    public record Kpi(BigDecimal current, BigDecimal previous, BigDecimal changePercent) {}

    public record MonthPoint(String month, BigDecimal sales, int orders) {}

    public record DayPoint(LocalDate date, BigDecimal sales, int orders, int customers) {}

    // Every sale dated in the period, by where it stands now. pending = confirmed, awaiting completion.
    public record StatusCounts(int completed, int pending, int quotations, int cancelled, int reversed) {}

    public record TopCustomer(String name, BigDecimal revenue, int orders) {}

    public record CategorySlice(String name, BigDecimal revenue, BigDecimal sharePercent) {}

    public record ProductRevenue(Long productId, String productName, BigDecimal revenue, BigDecimal quantity, boolean hasImage) {}

    // status: PAID, DUE (credit sale with a balance owed), PENDING (quotation/confirmed),
    // REVERSED or CANCELLED.
    public record RecentSale(Long saleId, String invoiceNumber, LocalDate saleDate, String customerName,
                             String products, BigDecimal amount, String status) {}
}

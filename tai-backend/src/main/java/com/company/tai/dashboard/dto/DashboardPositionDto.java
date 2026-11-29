package com.company.tai.dashboard.dto;

import java.math.BigDecimal;
import java.time.LocalDate;

// Where the business stands today, in money. Sales are completed invoices, VAT included.
// Profit and expenses come from the books (the same figures as the Profit & Loss) and are null
// for anyone without FINANCIAL_REPORT_VIEW; so are the balances below.
public record DashboardPositionDto(
        LocalDate today,
        Period salesToday,
        Period salesThisWeek,
        Period salesThisMonth,
        Period salesThisYear,
        Profit thisMonth,
        Profit thisYear,
        BigDecimal stockValue,
        BigDecimal customersOwe,
        long customersOwing,
        BigDecimal owedToSuppliers
) {
    public record Period(LocalDate from, BigDecimal amount, int count) {}

    // revenue is net of returns and before VAT; expenses exclude the cost of the goods sold.
    public record Profit(LocalDate from, BigDecimal revenue, BigDecimal costOfGoods, BigDecimal grossProfit,
                         BigDecimal expenses, BigDecimal netProfit) {}
}

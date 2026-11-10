package com.company.tai.reports.dto;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;

// Direct-method cash-flow statement: every movement in the cash-and-bank accounts for the period,
// grouped by activity. openingBalance + netChange == closingBalance by construction.
public record CashFlowReportDto(
        LocalDate startDate,
        LocalDate endDate,
        List<String> cashAccounts,
        BigDecimal openingBalance,
        Section operating,
        Section investing,
        Section financing,
        BigDecimal netChange,
        BigDecimal closingBalance
) {
    public record Section(List<Line> lines, BigDecimal total) {}

    // Positive = cash in, negative = cash out.
    public record Line(String label, BigDecimal amount) {}
}

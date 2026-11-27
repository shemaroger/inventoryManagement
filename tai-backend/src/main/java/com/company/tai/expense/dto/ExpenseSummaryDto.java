package com.company.tai.expense.dto;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;

// What was spent in a period, by category (amounts before reclaimed VAT — what the P&L shows).
public record ExpenseSummaryDto(LocalDate from, LocalDate to, BigDecimal total, long count, List<CategoryTotal> categories) {
    public record CategoryTotal(Long categoryId, String code, String name, BigDecimal total, long count) {}
}

package com.company.tai.expense.dto;

import com.company.tai.sales.entity.SalePaymentMethod;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;

// Expenses recorded in a period (voided ones left out), totalled by category, by how they were
// paid and by who recorded them, with every expense listed. paid = what left Cash/Bank;
// vat = VAT reclaimable on it; net = the cost to the business (paid − vat).
public record ExpenseReportDto(
        LocalDate from,
        LocalDate to,
        int count,
        BigDecimal paid,
        BigDecimal vat,
        BigDecimal net,
        int withReceipts,
        List<Group> byCategory,
        List<Group> byMethod,
        List<Group> byRecorder,
        List<ExpenseDto> expenses
) {
    // key: category code, payment method or user id; label: what to show.
    public record Group(String key, String label, int count, BigDecimal paid, BigDecimal vat, BigDecimal net) {}

    public static String methodLabel(SalePaymentMethod m) {
        return switch (m) {
            case CASH -> "Cash";
            case MOBILE_MONEY -> "Mobile money";
            case BANK_TRANSFER -> "Bank transfer";
            default -> m.name();
        };
    }
}

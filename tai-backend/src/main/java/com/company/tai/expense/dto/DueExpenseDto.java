package com.company.tai.expense.dto;

import com.company.tai.sales.entity.SalePaymentMethod;

import java.math.BigDecimal;
import java.time.LocalDate;

// One occurrence of a regular expense waiting to be recorded or skipped.
public record DueExpenseDto(
        Long recurringExpenseId,
        String name,
        String categoryName,
        String payee,
        LocalDate dueDate,
        // OVERDUE, TODAY or UPCOMING
        String when,
        BigDecimal suggestedAmount,
        boolean variableAmount,
        boolean hasVat,
        SalePaymentMethod paidMethod,
        Long paidAccountId,
        String paidAccountLabel
) {}

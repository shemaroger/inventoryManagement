package com.company.tai.expense.dto;

import com.company.tai.expense.entity.RecurringFrequency;
import com.company.tai.sales.entity.SalePaymentMethod;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;

public record RecurringExpenseDto(
        Long id,
        String name,
        Long categoryId,
        String categoryName,
        String payee,
        BigDecimal amount,
        boolean variableAmount,
        boolean hasVat,
        RecurringFrequency frequency,
        List<Integer> weekdays,
        String schedule,
        LocalDate startDate,
        LocalDate endDate,
        SalePaymentMethod paidMethod,
        Long paidAccountId,
        String paidAccountLabel,
        String notes,
        boolean active,
        // The earliest occurrence not yet recorded or skipped (may be overdue); null if none ahead.
        LocalDate nextDueDate,
        BigDecimal lastAmount,
        LocalDate lastPaidFor
) {}

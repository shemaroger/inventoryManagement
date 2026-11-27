package com.company.tai.expense.dto;

import com.company.tai.expense.entity.RecurringFrequency;
import com.company.tai.sales.entity.SalePaymentMethod;
import jakarta.validation.constraints.*;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;

public record RecurringExpenseRequest(
        @NotBlank @Size(max = 255) String name,
        @NotNull Long categoryId,
        @Size(max = 150) String payee,
        // The usual amount, VAT included.
        @NotNull @Positive BigDecimal amount,
        // True when it changes each time (the last amount paid is suggested).
        Boolean variableAmount,
        // Paid against a VAT invoice: 18% of each payment is reclaimed.
        Boolean hasVat,
        @NotNull RecurringFrequency frequency,
        // DAILY only: 1 = Monday … 7 = Sunday. Empty = every day.
        List<@Min(1) @Max(7) Integer> weekdays,
        @NotNull LocalDate startDate,
        LocalDate endDate,
        @NotNull SalePaymentMethod paidMethod,
        Long paidAccountId,
        @Size(max = 1000) String notes,
        Boolean active
) {}

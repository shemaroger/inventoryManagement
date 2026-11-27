package com.company.tai.expense.dto;

import com.company.tai.sales.entity.SalePaymentMethod;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.PositiveOrZero;
import jakarta.validation.constraints.Size;

import java.math.BigDecimal;
import java.time.LocalDate;

// Records one occurrence. Anything left empty comes from the regular expense: the amount (or
// the last amount paid, if it varies), the payment method and account, the VAT.
public record RecordOccurrenceRequest(
        @NotNull LocalDate dueDate,
        @Positive BigDecimal amount,
        // When it was actually paid; defaults to the due date (or today, if that's later).
        LocalDate expenseDate,
        SalePaymentMethod paidMethod,
        Long paidAccountId,
        @PositiveOrZero BigDecimal vatAmount,
        @Size(max = 100) String reference,
        @Size(max = 1000) String notes
) {}

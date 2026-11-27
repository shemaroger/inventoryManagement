package com.company.tai.expense.dto;

import com.company.tai.sales.entity.SalePaymentMethod;
import jakarta.validation.constraints.*;

import java.math.BigDecimal;
import java.time.LocalDate;

public record CreateExpenseRequest(
        @NotNull LocalDate expenseDate,
        @NotNull Long categoryId,
        @NotBlank @Size(max = 255) String description,
        @Size(max = 150) String payee,
        @Size(max = 100) String reference,
        // Total paid, VAT included.
        @NotNull @Positive BigDecimal amount,
        // The VAT part to reclaim, only when the supplier gave a VAT invoice. Empty or 0 = none.
        @PositiveOrZero BigDecimal vatAmount,
        @NotNull SalePaymentMethod paidMethod,
        // The company mobile money number or bank account it was paid from.
        Long paidAccountId,
        @Size(max = 1000) String notes
) {}

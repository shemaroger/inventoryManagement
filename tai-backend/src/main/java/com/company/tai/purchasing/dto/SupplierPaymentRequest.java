package com.company.tai.purchasing.dto;

import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;

import java.math.BigDecimal;
import java.time.LocalDate;

public record SupplierPaymentRequest(
        @NotNull @Positive BigDecimal amount,
        LocalDate paymentDate,
        String notes,
        // Empty = cash. Mobile money and bank transfers come out of Bank.
        com.company.tai.sales.entity.SalePaymentMethod paymentMethod,
        Long accountId
) {}

package com.company.tai.opening.dto;

import jakarta.validation.Valid;
import jakarta.validation.constraints.*;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;

public record OpeningBalanceRequest(
        // The day the figures are for — usually the day before the business starts using TAI.
        @NotNull LocalDate asOfDate,
        @PositiveOrZero BigDecimal cash,
        @Valid List<Bank> banks,
        @Valid List<Stock> stock,
        @Size(max = 1000) String notes
) {
    // paymentAccountId empty = a bank account not listed in Settings.
    public record Bank(Long paymentAccountId, @NotNull @PositiveOrZero BigDecimal amount) {}

    // unitCost empty = the product's cost price.
    public record Stock(@NotNull Long productId, @NotNull Long warehouseId, @NotNull @Positive BigDecimal quantity, @PositiveOrZero BigDecimal unitCost) {}
}

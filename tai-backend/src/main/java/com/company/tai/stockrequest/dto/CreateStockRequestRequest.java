package com.company.tai.stockrequest.dto;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;

import java.math.BigDecimal;
import java.util.List;

public record CreateStockRequestRequest(
        @NotNull Long warehouseId,
        @Size(max = 1000) String notes,
        @NotEmpty @Valid List<Line> lines
) {
    public record Line(
            @NotNull Long productId,
            @NotNull @Positive BigDecimal quantity
    ) {}
}

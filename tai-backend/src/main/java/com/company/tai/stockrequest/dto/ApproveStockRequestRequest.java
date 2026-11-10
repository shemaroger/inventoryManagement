package com.company.tai.stockrequest.dto;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.PositiveOrZero;
import jakarta.validation.constraints.Size;

import java.math.BigDecimal;
import java.util.List;

// `lines` is optional: omitted lines are approved at the requested quantity. A line approved at 0
// is dropped from the eventual purchase order.
public record ApproveStockRequestRequest(
        @Size(max = 500) String note,
        @Valid List<Line> lines
) {
    public record Line(
            @NotNull Long lineId,
            @NotNull @PositiveOrZero BigDecimal approvedQuantity
    ) {}
}

package com.company.tai.stockrequest.dto;

import com.company.tai.purchasing.entity.PurchasePaymentType;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.PositiveOrZero;

import java.math.BigDecimal;
import java.util.List;

// `lines` optionally overrides each line's unit cost (default: the product's cost price).
public record CreatePoFromStockRequestRequest(
        @NotNull Long supplierId,
        PurchasePaymentType paymentType,
        @Valid List<Line> lines
) {
    public record Line(
            @NotNull Long lineId,
            @NotNull @PositiveOrZero BigDecimal unitCost
    ) {}
}

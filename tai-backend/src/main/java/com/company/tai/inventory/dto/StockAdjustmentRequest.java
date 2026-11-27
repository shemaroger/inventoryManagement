package com.company.tai.inventory.dto;

import com.company.tai.inventory.entity.AdjustmentType;
import jakarta.validation.constraints.AssertTrue;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.PositiveOrZero;

import java.math.BigDecimal;

public record StockAdjustmentRequest(
        @NotNull Long productId,
        @NotNull Long warehouseId,
        @NotNull AdjustmentType adjustmentType,
        // For RECOUNT this is the quantity counted on the shelf (0 allowed); for every
        // other type it is how much to add or remove (must be above zero).
        @NotNull @PositiveOrZero BigDecimal quantity,
        String reason
) {
    @AssertTrue(message = "quantity must be greater than zero")
    public boolean isQuantityValidForType() {
        return quantity == null || adjustmentType == AdjustmentType.RECOUNT || quantity.signum() > 0;
    }
}

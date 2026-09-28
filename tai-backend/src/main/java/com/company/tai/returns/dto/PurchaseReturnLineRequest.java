package com.company.tai.returns.dto;

import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;

import java.math.BigDecimal;

public record PurchaseReturnLineRequest(
        @NotNull Long purchaseOrderLineId,
        @NotNull @Positive BigDecimal quantity
) {}

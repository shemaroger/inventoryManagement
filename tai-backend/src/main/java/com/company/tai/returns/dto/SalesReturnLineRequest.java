package com.company.tai.returns.dto;

import com.company.tai.returns.entity.ReturnedItemCondition;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;

import java.math.BigDecimal;

public record SalesReturnLineRequest(
        @NotNull Long saleLineId,
        @NotNull @Positive BigDecimal quantity,
        @NotNull ReturnedItemCondition condition
) {}

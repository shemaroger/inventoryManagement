package com.company.tai.asset.dto;

import com.company.tai.sales.entity.SalePaymentMethod;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.PositiveOrZero;
import jakarta.validation.constraints.Size;

import java.math.BigDecimal;
import java.time.LocalDate;

// Sold (proceeds > 0, received by `method`) or written off (proceeds 0: scrapped, stolen…).
public record DisposeFixedAssetRequest(
        @NotNull LocalDate disposalDate,
        @NotNull @PositiveOrZero BigDecimal proceeds,
        SalePaymentMethod method,
        Long accountId,
        @NotBlank @Size(max = 500) String reason
) {}

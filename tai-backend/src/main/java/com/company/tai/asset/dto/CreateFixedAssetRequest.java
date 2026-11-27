package com.company.tai.asset.dto;

import com.company.tai.asset.entity.AssetCategory;
import com.company.tai.asset.entity.AssetFunding;
import com.company.tai.sales.entity.SalePaymentMethod;
import jakarta.validation.constraints.*;

import java.math.BigDecimal;
import java.time.LocalDate;

public record CreateFixedAssetRequest(
        @NotBlank @Size(max = 255) String name,
        @NotNull AssetCategory category,
        @Size(max = 100) String serialNumber,
        @Size(max = 150) String location,
        @Size(max = 150) String assignedTo,
        @Size(max = 150) String supplier,
        @Size(max = 100) String invoiceReference,
        @NotNull LocalDate acquisitionDate,
        // What was paid (or what it's worth, for one already owned), VAT included.
        @NotNull @Positive BigDecimal amountPaid,
        @PositiveOrZero BigDecimal vatAmount,
        // Empty = the category's usual life. Ignored for land.
        @Positive @Max(1200) Integer usefulLifeMonths,
        @PositiveOrZero BigDecimal residualValue,
        @NotNull AssetFunding funding,
        // PAID only.
        SalePaymentMethod paidMethod,
        Long paidAccountId,
        // EXISTING only: depreciation already taken. Empty = worked out from the acquisition date.
        @PositiveOrZero BigDecimal openingDepreciation,
        @Size(max = 1000) String notes
) {}

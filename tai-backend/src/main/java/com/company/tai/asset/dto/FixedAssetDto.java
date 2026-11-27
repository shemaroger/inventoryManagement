package com.company.tai.asset.dto;

import com.company.tai.asset.entity.AssetCategory;
import com.company.tai.asset.entity.AssetFunding;
import com.company.tai.asset.entity.AssetStatus;
import com.company.tai.sales.entity.SalePaymentMethod;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.List;

public record FixedAssetDto(
        Long id,
        String assetNumber,
        String name,
        AssetCategory category,
        String categoryLabel,
        String serialNumber,
        String location,
        String assignedTo,
        String supplier,
        String invoiceReference,
        LocalDate acquisitionDate,
        BigDecimal amountPaid,
        BigDecimal vatAmount,
        BigDecimal cost,
        Integer usefulLifeMonths,
        BigDecimal residualValue,
        BigDecimal monthlyDepreciation,
        YearMonth depreciationFrom,
        YearMonth depreciationUntil,
        AssetFunding funding,
        SalePaymentMethod paidMethod,
        Long paidAccountId,
        String paidAccountLabel,
        BigDecimal openingDepreciation,
        // Nothing charged yet: every value can still be edited, and it can be deleted.
        boolean depreciationCharged,
        BigDecimal accumulatedDepreciation,
        BigDecimal bookValue,
        AssetStatus status,
        LocalDate disposalDate,
        BigDecimal disposalProceeds,
        SalePaymentMethod disposalMethod,
        String disposalAccountLabel,
        String disposalReason,
        // Proceeds minus book value at disposal (negative = loss).
        BigDecimal gainOrLoss,
        String voidReason,
        String notes,
        Long acquisitionEntryId,
        Long disposalEntryId,
        String createdByName,
        Instant createdAt,
        // Detail view only: what has been charged, then what is still to come.
        List<ScheduleRow> schedule
) {
    public record ScheduleRow(YearMonth month, BigDecimal amount, BigDecimal accumulated, BigDecimal bookValue, boolean posted) {}
}

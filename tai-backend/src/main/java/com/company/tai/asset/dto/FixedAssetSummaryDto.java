package com.company.tai.asset.dto;

import java.math.BigDecimal;
import java.time.YearMonth;
import java.util.List;

public record FixedAssetSummaryDto(
        long inUse,
        BigDecimal cost,
        BigDecimal accumulatedDepreciation,
        BigDecimal bookValue,
        BigDecimal monthlyDepreciation,
        List<CategoryTotal> categories,
        // The month that has ended but isn't depreciated yet (null if up to date), and how much.
        YearMonth pendingMonth,
        BigDecimal pendingAmount,
        YearMonth lastDepreciatedMonth
) {
    public record CategoryTotal(String category, String label, long count, BigDecimal cost, BigDecimal bookValue) {}
}

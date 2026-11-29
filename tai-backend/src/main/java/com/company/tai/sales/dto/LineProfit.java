package com.company.tai.sales.dto;

import java.math.BigDecimal;

// The profit on one sale line. Amounts exclude VAT. minUnitPrice is the lowest net unit price
// (after discount) allowed without approval; belowMinimum means this line needs one.
// costMissing: the product has no cost price, so its profit can't be known.
public record LineProfit(
        BigDecimal unitCost,
        BigDecimal netUnitPrice,
        BigDecimal revenue,
        BigDecimal cost,
        BigDecimal profit,
        BigDecimal marginPercent,
        BigDecimal minMarginPercent,
        BigDecimal minUnitPrice,
        boolean belowMinimum,
        boolean costMissing
) {}

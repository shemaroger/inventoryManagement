package com.company.tai.reports.dto;

import java.math.BigDecimal;
import java.time.LocalDate;

public record VatReportDto(
        LocalDate startDate,
        LocalDate endDate,
        BigDecimal outputVat,
        BigDecimal inputVat,
        BigDecimal netVatPayable,
        // Owed to RRA for everything up to endDate (earlier unpaid months and credit carried
        // forward included); negative = a credit to carry forward.
        BigDecimal balanceDue,
        // Set once the VAT return up to endDate has been recorded as paid.
        java.time.LocalDate settledOn,
        Long settlementEntryId,
        BigDecimal settledAmount
) {}

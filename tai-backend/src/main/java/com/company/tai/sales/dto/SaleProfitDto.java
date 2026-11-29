package com.company.tai.sales.dto;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;

// The profit on a whole sale (VAT excluded) and where it stands against the minimum margin.
// needsApproval: some line is below its minimum and nobody has approved the prices yet.
public record SaleProfitDto(
        BigDecimal revenue,
        BigDecimal cost,
        BigDecimal profit,
        BigDecimal marginPercent,
        int linesBelowMinimum,
        boolean needsApproval,
        String approvedByName,
        Instant approvedAt,
        String approvalNote,
        List<LineProfit> lines
) {}

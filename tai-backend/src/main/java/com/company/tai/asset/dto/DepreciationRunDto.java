package com.company.tai.asset.dto;

import java.math.BigDecimal;
import java.time.YearMonth;
import java.util.List;

public record DepreciationRunDto(YearMonth month, int assets, BigDecimal total, Long journalEntryId, List<Line> lines) {
    public record Line(Long assetId, String assetNumber, String name, BigDecimal amount) {}
}

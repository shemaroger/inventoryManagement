package com.company.tai.opening.dto;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;

public record OpeningBalanceDto(
        Long id,
        LocalDate asOfDate,
        BigDecimal cash,
        BigDecimal bankTotal,
        BigDecimal stockTotal,
        BigDecimal capital,
        Long journalEntryId,
        String notes,
        String createdByName,
        Instant createdAt,
        // Undo is possible only while nothing else has been posted.
        boolean canUndo,
        List<Line> lines
) {
    public record Line(String kind, String label, BigDecimal quantity, BigDecimal unitCost, BigDecimal amount) {}
}

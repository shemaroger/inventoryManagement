package com.company.tai.accounting.dto;

import com.company.tai.accounting.entity.JournalSourceType;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;

public record JournalEntryDto(
        Long id,
        LocalDate entryDate,
        String description,
        String reference,
        JournalSourceType sourceType,
        Long sourceId,
        List<JournalEntryLineDto> lines,
        BigDecimal totalDebit,
        BigDecimal totalCredit,
        String createdByName,
        Instant createdAt,
        // Set on a REVERSAL: the entry it cancels. Set on a reversed entry: the reversal.
        Long reversesEntryId,
        Long reversedByEntryId,
        // Whether POST /{id}/reverse would accept this entry (MANUAL/EXPENSE, not yet reversed).
        boolean reversible
) {}

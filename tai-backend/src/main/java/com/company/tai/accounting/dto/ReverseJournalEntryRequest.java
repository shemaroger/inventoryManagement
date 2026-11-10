package com.company.tai.accounting.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

import java.time.LocalDate;

public record ReverseJournalEntryRequest(
        LocalDate reversalDate,
        @NotBlank @Size(max = 300) String reason
) {}

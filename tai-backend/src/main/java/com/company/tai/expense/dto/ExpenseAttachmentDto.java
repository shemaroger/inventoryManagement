package com.company.tai.expense.dto;

import java.time.Instant;

public record ExpenseAttachmentDto(Long id, String fileName, String contentType, long sizeBytes,
                                   String uploadedByName, Instant uploadedAt) {}

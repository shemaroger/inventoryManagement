package com.company.tai.stockrequest.dto;

import com.company.tai.stockrequest.entity.StockRequestSource;
import com.company.tai.stockrequest.entity.StockRequestStatus;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;

public record StockRequestDto(
        Long id,
        String requestNumber,
        Long warehouseId,
        String warehouseName,
        StockRequestStatus status,
        StockRequestSource source,
        String notes,
        List<Line> lines,
        Long requestedById,
        String requestedByName,
        String reviewedByName,
        Instant reviewedAt,
        String reviewNote,
        Long purchaseOrderId,
        Instant createdAt,
        Instant updatedAt
) {
    // currentStock / reorderLevel / unitCost are live values at read time, so the approver sees
    // today's stock — not what it was when the request was raised.
    public record Line(
            Long id,
            Long productId,
            String productName,
            String productSku,
            BigDecimal requestedQuantity,
            BigDecimal approvedQuantity,
            BigDecimal currentStock,
            BigDecimal reorderLevel,
            BigDecimal unitCost,
            Long reorderSuggestionId
    ) {}
}

package com.company.tai.returns.dto;

import java.math.BigDecimal;
import java.util.List;

// Exactly what POST /api/sales/{id}/reverse would do right now, so the user can confirm it.
public record SaleReversalPreviewDto(
        Long saleId,
        String invoiceNumber,
        List<Line> lines,
        BigDecimal subtotal,
        BigDecimal vatAmount,
        BigDecimal totalAmount,
        BigDecimal creditedAmount,
        BigDecimal refundAmount,
        boolean refundRequired
) {
    public record Line(
            Long saleLineId,
            String productName,
            String productSku,
            BigDecimal quantity,
            BigDecimal lineTotal
    ) {}
}

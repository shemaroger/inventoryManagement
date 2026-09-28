package com.company.tai.returns.dto;

import com.company.tai.returns.entity.RefundMethod;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;

public record PurchaseReturnDto(
        Long id,
        String returnNumber,
        Long purchaseOrderId,
        Long supplierId,
        String supplierName,
        String warehouseName,
        LocalDate returnDate,
        RefundMethod refundMethod,
        String reason,
        List<Line> lines,
        BigDecimal subtotal,
        BigDecimal vatAmount,
        BigDecimal totalAmount,
        String createdByName,
        Instant createdAt
) {
    public record Line(
            Long id,
            Long purchaseOrderLineId,
            Long productId,
            String productName,
            String productSku,
            BigDecimal quantity,
            BigDecimal unitCost,
            BigDecimal lineTotal
    ) {}
}

package com.company.tai.returns.dto;

import com.company.tai.returns.entity.RefundMethod;
import com.company.tai.returns.entity.ReturnedItemCondition;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;

public record SalesReturnDto(
        Long id,
        String returnNumber,
        Long saleId,
        String saleInvoiceNumber,
        Long customerId,
        String customerName,
        String warehouseName,
        LocalDate returnDate,
        RefundMethod refundMethod,
        String reason,
        List<Line> lines,
        BigDecimal subtotal,
        BigDecimal vatAmount,
        BigDecimal totalAmount,
        BigDecimal creditedAmount,
        BigDecimal refundedAmount,
        boolean reversal,
        String createdByName,
        Instant createdAt
) {
    public record Line(
            Long id,
            Long saleLineId,
            Long productId,
            String productName,
            String productSku,
            BigDecimal quantity,
            BigDecimal unitPrice,
            BigDecimal discountPercent,
            BigDecimal lineTotal,
            ReturnedItemCondition condition
    ) {}
}

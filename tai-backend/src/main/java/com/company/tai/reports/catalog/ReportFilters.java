package com.company.tai.reports.catalog;

import java.time.LocalDate;

public record ReportFilters(
        LocalDate from,
        LocalDate to,
        Long warehouseId,
        Long branchId,
        Long customerId,
        Long sellerId,
        Long productId,
        Long categoryId,
        Long supplierId,
        String method,
        Long accountId,
        String paymentType,
        String movementType,
        String groupBy,
        String source,
        Integer year,
        Boolean onlyLow,
        String status
) {}

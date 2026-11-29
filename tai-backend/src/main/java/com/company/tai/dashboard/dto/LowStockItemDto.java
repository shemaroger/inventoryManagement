package com.company.tai.dashboard.dto;

import java.math.BigDecimal;

// A product at or below its reorder level in one warehouse.
public record LowStockItemDto(Long productId, String productName, String productSku, String warehouseName,
                              BigDecimal quantity, BigDecimal reorderLevel, String unitName) {}

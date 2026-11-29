package com.company.tai.inventory.dto;

// minMarginPercent: lowest margin a sale of this category may make without approval; null = company default.
public record CategoryDto(Long id, String name, Long parentId, java.math.BigDecimal minMarginPercent) {}

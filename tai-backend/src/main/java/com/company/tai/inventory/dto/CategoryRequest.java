package com.company.tai.inventory.dto;

import jakarta.validation.constraints.NotBlank;

public record CategoryRequest(@NotBlank String name, Long parentId,
                              @jakarta.validation.constraints.DecimalMin("0") @jakarta.validation.constraints.DecimalMax("99.99") java.math.BigDecimal minMarginPercent) {}

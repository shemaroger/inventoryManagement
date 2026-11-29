package com.company.tai.company.dto;

import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.NotNull;

import java.math.BigDecimal;

// The lowest margin (%) any sale may make without a manager's approval, unless its product or
// category sets its own. 0 = only selling below cost needs approval.
public record PricingPolicyDto(@NotNull @DecimalMin("0") @DecimalMax("99.99") BigDecimal minMarginPercent) {}

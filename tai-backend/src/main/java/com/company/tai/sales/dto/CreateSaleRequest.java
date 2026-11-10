package com.company.tai.sales.dto;

import com.company.tai.sales.entity.PaymentType;
import com.company.tai.sales.entity.SalePaymentMethod;
import jakarta.validation.Valid;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;

public record CreateSaleRequest(
        @NotNull Long customerId,
        @NotNull Long warehouseId,
        LocalDate saleDate,
        @NotNull PaymentType paymentType,
        String notes,
        // Partial payment: only with paymentType CREDIT; must be less than the sale total.
        @DecimalMin("0") BigDecimal depositAmount,
        SalePaymentMethod depositMethod,
        @NotEmpty @Valid List<SaleLineRequest> lines
) {}

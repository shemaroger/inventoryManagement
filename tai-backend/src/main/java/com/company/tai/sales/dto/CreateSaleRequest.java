package com.company.tai.sales.dto;

import com.company.tai.sales.entity.PaymentType;
import com.company.tai.sales.entity.SalePaymentMethod;
import jakarta.validation.Valid;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;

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
        // The mobile money number or bank account that received it.
        Long depositAccountId,
        // Split payment: one line per method. When given, it replaces depositAmount/depositMethod/
        // depositAccountId. On a CASH sale the lines add up to the total (one line may leave the
        // amount empty to mean "the rest"); on a CREDIT sale they are the part paid now.
        @Valid List<PaidWith> paidWith,
        @NotEmpty @Valid List<SaleLineRequest> lines
) {
    public record PaidWith(@NotNull SalePaymentMethod method, Long accountId, @Positive BigDecimal amount) {}
}

package com.company.tai.company.dto;

import com.company.tai.sales.entity.SalePaymentMethod;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

public record PaymentAccountRequest(
        @NotNull SalePaymentMethod method,
        @NotBlank @Size(max = 100) String provider,
        @NotBlank @Size(max = 50) String accountNumber,
        @Size(max = 150) String accountName,
        Boolean active
) {}

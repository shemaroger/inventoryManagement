package com.company.tai.company.dto;

import com.company.tai.sales.entity.SalePaymentMethod;

public record PaymentAccountDto(
        Long id,
        SalePaymentMethod method,
        String provider,
        String accountNumber,
        String accountName,
        boolean active,
        String label
) {}

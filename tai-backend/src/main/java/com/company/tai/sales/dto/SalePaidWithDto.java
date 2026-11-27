package com.company.tai.sales.dto;

import com.company.tai.sales.entity.SalePaymentMethod;

import java.math.BigDecimal;

public record SalePaidWithDto(SalePaymentMethod method, Long accountId, String accountLabel, BigDecimal amount) {}

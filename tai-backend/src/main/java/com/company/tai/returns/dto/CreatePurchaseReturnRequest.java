package com.company.tai.returns.dto;

import com.company.tai.returns.entity.RefundMethod;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import java.time.LocalDate;
import java.util.List;

public record CreatePurchaseReturnRequest(
        LocalDate returnDate,
        @NotNull RefundMethod refundMethod,
        @NotBlank @Size(max = 500) String reason,
        @NotEmpty @Valid List<PurchaseReturnLineRequest> lines
) {}

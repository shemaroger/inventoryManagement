package com.company.tai.returns.dto;

import com.company.tai.returns.entity.RefundMethod;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

import java.time.LocalDate;

public record ReverseSaleRequest(
        LocalDate reversalDate,
        // How to hand back money the customer already paid on this sale. Required only when
        // there is something to refund (see SaleReversalPreviewDto.refundRequired); anything still
        // owed on a CREDIT sale is always cleared from their account.
        RefundMethod refundMethod,
        @NotBlank @Size(max = 500) String reason
) {}

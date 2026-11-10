package com.company.tai.stockrequest.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

public record RejectStockRequestRequest(
        @NotBlank @Size(max = 500) String reason
) {}

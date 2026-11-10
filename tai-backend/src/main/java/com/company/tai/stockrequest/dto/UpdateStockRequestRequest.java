package com.company.tai.stockrequest.dto;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.Size;

import java.util.List;

// Replaces the products, quantities and notes of a PENDING request. The warehouse stays as it
// was. Products left out are removed; new ones are added.
public record UpdateStockRequestRequest(
        @Size(max = 1000) String notes,
        @NotEmpty @Valid List<CreateStockRequestRequest.Line> lines
) {}

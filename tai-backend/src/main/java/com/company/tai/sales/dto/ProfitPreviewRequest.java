package com.company.tai.sales.dto;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;

import java.util.List;

// The lines as they are being typed — nothing is saved.
public record ProfitPreviewRequest(@NotNull List<@Valid SaleLineRequest> lines) {}

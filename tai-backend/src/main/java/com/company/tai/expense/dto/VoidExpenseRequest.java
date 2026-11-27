package com.company.tai.expense.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

public record VoidExpenseRequest(@NotBlank @Size(max = 500) String reason) {}

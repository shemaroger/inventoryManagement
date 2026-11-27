package com.company.tai.expense.dto;

import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import java.time.LocalDate;

public record SkipOccurrenceRequest(@NotNull LocalDate dueDate, @Size(max = 500) String reason) {}

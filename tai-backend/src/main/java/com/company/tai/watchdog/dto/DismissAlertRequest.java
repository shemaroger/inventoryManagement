package com.company.tai.watchdog.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

public record DismissAlertRequest(@NotBlank @Size(max = 500) String reason) {}

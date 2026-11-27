package com.company.tai.asset.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

public record VoidFixedAssetRequest(@NotBlank @Size(max = 500) String reason) {}

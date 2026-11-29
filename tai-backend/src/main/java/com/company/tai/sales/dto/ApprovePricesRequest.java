package com.company.tai.sales.dto;

import jakarta.validation.constraints.Size;

public record ApprovePricesRequest(@Size(max = 500) String note) {}

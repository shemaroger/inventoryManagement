package com.company.tai.stockrequest.dto;

import java.util.List;

public record StockRequestGenerationResultDto(
        int requestsCreated,
        int linesCreated,
        List<String> requestNumbers
) {}

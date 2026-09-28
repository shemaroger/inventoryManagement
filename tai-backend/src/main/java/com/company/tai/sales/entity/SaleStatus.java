package com.company.tai.sales.entity;

public enum SaleStatus {
    QUOTATION,
    CONFIRMED,
    COMPLETED,
    CANCELLED,
    // A COMPLETED sale undone in full by a reversal credit note — see SalesReturnService.reverse().
    REVERSED
}

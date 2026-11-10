package com.company.tai.accounting.entity;

public enum JournalSourceType {
    MANUAL,
    SALE,
    PURCHASE,
    PAYMENT,
    EXPENSE,
    ADJUSTMENT,
    CLOSING,
    SALES_RETURN,
    PURCHASE_RETURN,
    // Swaps every line of an earlier MANUAL/EXPENSE entry — see JournalService.reverse().
    REVERSAL
}

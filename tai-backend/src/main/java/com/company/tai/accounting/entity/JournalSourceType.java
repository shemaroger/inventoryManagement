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
    // Fixed assets: acquisition and disposal (ASSET), monthly depreciation (DEPRECIATION).
    ASSET,
    DEPRECIATION,
    // VAT return paid to RRA (or credit carried forward): clears VAT Payable against Input VAT.
    VAT_SETTLEMENT,
    // Swaps every line of an earlier MANUAL/EXPENSE entry — see JournalService.reverse().
    REVERSAL
}

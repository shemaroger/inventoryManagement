package com.company.tai.expense.entity;

public enum ExpenseStatus {
    RECORDED,
    // Undone with a reason: its journal entry was reversed. Kept on record, never deleted.
    VOIDED
}

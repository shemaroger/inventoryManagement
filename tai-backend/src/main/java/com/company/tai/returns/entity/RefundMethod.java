package com.company.tai.returns.entity;

// How the value of a return is settled. CASH credits/debits the Cash account; MOBILE_MONEY and
// BANK_TRANSFER go through Bank (same mapping JournalService uses for SalePaymentMethod).
// ACCOUNT_CREDIT settles against the customer's receivable / the supplier's payable instead of
// moving money, and is only possible on CREDIT sales / CREDIT purchase orders.
public enum RefundMethod {
    CASH,
    MOBILE_MONEY,
    BANK_TRANSFER,
    ACCOUNT_CREDIT;

    public boolean movesMoney() {
        return this != ACCOUNT_CREDIT;
    }
}

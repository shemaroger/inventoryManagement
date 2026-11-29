package com.company.tai.notification.entity;

public enum NotificationType {
    OUT_OF_STOCK,
    STOCK_REQUEST_CREATED,
    STOCK_REQUEST_APPROVED,
    STOCK_REQUEST_REJECTED,
    STOCK_REQUEST_ORDERED,
    // The accounting watchdog found a problem in the books.
    ACCOUNTING_ALERT,
    // A sale is priced below the minimum margin and waits for a manager.
    SALE_PRICE_APPROVAL
}

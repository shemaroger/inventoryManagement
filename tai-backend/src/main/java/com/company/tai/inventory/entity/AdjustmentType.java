package com.company.tai.inventory.entity;

public enum AdjustmentType {
    INCREASE,
    DECREASE,
    DAMAGE,
    LOST,
    TRANSFER_IN,
    TRANSFER_OUT,
    RECOUNT,
    // Written only by the returns module (customer goods restocked / goods sent back to a
    // supplier), which posts its own journal entry — never accepted from POST /api/stock/adjustments.
    RETURN_IN,
    RETURN_OUT
}

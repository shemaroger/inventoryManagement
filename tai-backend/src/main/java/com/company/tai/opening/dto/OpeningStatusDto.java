package com.company.tai.opening.dto;

// Whether opening balances have been posted yet, and if so what they were.
public record OpeningStatusDto(boolean posted, OpeningBalanceDto openingBalance, long otherEntries) {}

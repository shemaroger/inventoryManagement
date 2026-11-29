package com.company.tai.expense.dto;

import com.company.tai.sales.entity.SalePaymentMethod;

import java.math.BigDecimal;
import java.util.List;

// Choices for the "What was it for?" and "Paid to" dropdowns: what this business has recorded
// before (most used first, with what it was last time), then common expenses not used yet.
public record ExpenseSuggestionsDto(List<Item> items, List<String> payees) {

    // timesUsed = 0 for a common expense that hasn't been recorded yet; the "last" fields are
    // then empty.
    public record Item(Long categoryId, String categoryName, String description, long timesUsed,
                       BigDecimal lastAmount, String lastPayee, SalePaymentMethod lastMethod, Long lastAccountId) {}
}

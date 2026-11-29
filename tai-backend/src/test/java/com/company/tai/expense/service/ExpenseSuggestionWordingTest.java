package com.company.tai.expense.service;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

/** A monthly or daily expense is offered once in the dropdown, without its date. */
class ExpenseSuggestionWordingTest {

    @Test
    void datedSuffixIsDropped() {
        assertEquals("Huye shop rent", ExpenseService.undated("Huye shop rent (November 2026)"));
        assertEquals("Casual loaders", ExpenseService.undated("Casual loaders (Fri 27 Nov 2026)"));
        assertEquals("Staff salaries", ExpenseService.undated("  Staff salaries (2026-11)  "));
    }

    @Test
    void otherBracketsStay() {
        assertEquals("Electricity (Cash Power)", ExpenseService.undated("Electricity (Cash Power)"));
        assertEquals("Fuel — truck RAD 123", ExpenseService.undated("Fuel — truck RAD 123"));
        assertEquals("(2026)", ExpenseService.undated("(2026)"));
    }
}

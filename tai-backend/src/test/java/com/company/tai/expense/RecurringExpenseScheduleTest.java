package com.company.tai.expense;

import com.company.tai.expense.entity.RecurringExpense;
import com.company.tai.expense.entity.RecurringFrequency;
import org.junit.jupiter.api.Test;

import java.time.LocalDate;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class RecurringExpenseScheduleTest {

    private static RecurringExpense of(RecurringFrequency f, String start, String weekdays) {
        return RecurringExpense.builder().frequency(f).startDate(LocalDate.parse(start)).weekdays(weekdays).build();
    }

    @Test
    void daily_onChosenWeekdaysOnly() {
        RecurringExpense r = of(RecurringFrequency.DAILY, "2026-11-02", "1,2,3,4,5,6"); // Mon–Sat
        assertTrue(r.occursOn(LocalDate.parse("2026-11-28")));  // Saturday
        assertFalse(r.occursOn(LocalDate.parse("2026-11-29"))); // Sunday
        assertFalse(r.occursOn(LocalDate.parse("2026-11-01"))); // before the start
    }

    @Test
    void monthly_onTheLastDayWhenTheMonthIsShorter() {
        RecurringExpense r = of(RecurringFrequency.MONTHLY, "2026-01-31", null);
        assertTrue(r.occursOn(LocalDate.parse("2026-02-28")));
        assertTrue(r.occursOn(LocalDate.parse("2026-04-30")));
        assertFalse(r.occursOn(LocalDate.parse("2026-04-29")));
        assertTrue(r.occursOn(LocalDate.parse("2026-05-31")));
    }

    @Test
    void weekly_yearly_andEndDate() {
        RecurringExpense weekly = of(RecurringFrequency.WEEKLY, "2026-11-06", null); // Friday
        assertTrue(weekly.occursOn(LocalDate.parse("2026-11-27")));
        assertFalse(weekly.occursOn(LocalDate.parse("2026-11-26")));
        RecurringExpense yearly = of(RecurringFrequency.YEARLY, "2025-03-15", null);
        assertTrue(yearly.occursOn(LocalDate.parse("2026-03-15")));
        assertFalse(yearly.occursOn(LocalDate.parse("2026-04-15")));
        weekly.setEndDate(LocalDate.parse("2026-11-20"));
        assertFalse(weekly.occursOn(LocalDate.parse("2026-11-27")));
    }
}

package com.company.tai.returns.service;

import com.company.tai.common.exception.BusinessRuleException;

import java.time.LocalDate;

final class ReturnDates {

    private ReturnDates() {}

    // A return is dated today unless the user says otherwise (e.g. recording yesterday's
    // walk-in return), but never in the future and never before the goods left/arrived.
    static LocalDate resolve(LocalDate requested, LocalDate earliest, String earliestLabel) {
        LocalDate date = requested != null ? requested : LocalDate.now();
        if (date.isAfter(LocalDate.now())) {
            throw new BusinessRuleException("Return date " + date + " cannot be in the future");
        }
        if (earliest != null && date.isBefore(earliest)) {
            throw new BusinessRuleException("Return date " + date + " cannot be before " + earliestLabel + " (" + earliest + ")");
        }
        return date;
    }
}

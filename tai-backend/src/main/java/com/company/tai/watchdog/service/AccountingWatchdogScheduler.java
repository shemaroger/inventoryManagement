package com.company.tai.watchdog.service;

import lombok.RequiredArgsConstructor;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

// Keeps checking the books: every hour, and right after the month-end jobs on the 1st
// (depreciation 02:30, closing 03:00).
@Component
@RequiredArgsConstructor
public class AccountingWatchdogScheduler {

    private static final Logger log = LoggerFactory.getLogger(AccountingWatchdogScheduler.class);

    private final AccountingWatchdogService watchdog;

    @Scheduled(cron = "0 20 * * * *")
    public void hourly() {
        runSafely();
    }

    @Scheduled(cron = "0 45 3 1 * *")
    public void afterMonthEnd() {
        runSafely();
    }

    private void runSafely() {
        try {
            watchdog.run("SCHEDULED");
        } catch (Exception e) {
            log.warn("Accounting checks could not run: {}", e.getMessage());
        }
    }
}

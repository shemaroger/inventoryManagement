package com.company.tai.asset.service;

import lombok.RequiredArgsConstructor;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.time.YearMonth;

// Posts last month's depreciation at 02:30 on the 1st — before PeriodClosingScheduler closes
// the month at 03:00, so the month's profit includes it.
@Component
@RequiredArgsConstructor
public class DepreciationScheduler {

    private static final Logger log = LoggerFactory.getLogger(DepreciationScheduler.class);

    private final FixedAssetService fixedAssetService;

    @Scheduled(cron = "0 30 2 1 * *")
    public void depreciateLastMonth() {
        YearMonth month = YearMonth.now().minusMonths(1);
        try {
            var run = fixedAssetService.run(month);
            log.info("Depreciation for {} posted: {} assets, {}", month, run.assets(), run.total());
        } catch (Exception e) {
            // Nothing to depreciate is the usual reason — not a failure.
            log.info("Depreciation for {} not posted: {}", month, e.getMessage());
        }
    }
}

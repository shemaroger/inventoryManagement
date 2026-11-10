package com.company.tai.reorder.service;

import lombok.RequiredArgsConstructor;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

// Lives in its own bean so the calls go through the Spring proxies and run in their own
// transactions — a @Scheduled method calling runEvaluation() on its own class would bypass
// @Transactional, and changes to existing suggestions would silently never be saved.
//
// Stock movements trigger the same work immediately (ReorderAutomation); this periodic sweep is
// the safety net for anything missed, e.g. a reorder level changed on a product.
@Component
@RequiredArgsConstructor
public class ReorderScheduler {

    private final ReorderAutomation reorderAutomation;

    // Interval configurable via app.reorder.schedule-cron in application.yaml — default every 6 hours.
    @Scheduled(cron = "${app.reorder.schedule-cron:0 0 */6 * * *}")
    public void run() {
        reorderAutomation.runFullCycle();
    }
}

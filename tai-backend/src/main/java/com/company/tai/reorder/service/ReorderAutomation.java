package com.company.tai.reorder.service;

import com.company.tai.inventory.event.StockLevelChangedEvent;
import com.company.tai.reorder.dto.ReorderRefreshResultDto;
import com.company.tai.stockrequest.dto.StockRequestGenerationResultDto;
import com.company.tai.stockrequest.service.RestockNotifier;
import com.company.tai.stockrequest.service.StockRequestService;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.task.TaskExecutor;
import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;

import java.util.concurrent.locks.ReentrantLock;

/**
 * Runs restocking without anyone having to start it:
 * <ol>
 *   <li>the moment a stock movement is committed, re-check that product in that warehouse;</li>
 *   <li>raise (or update / close) its reorder suggestion;</li>
 *   <li>turn open suggestions into a stock request for approval — which notifies the approvers;</li>
 *   <li>if the product just ran out, alert the people who look after stock straight away.</li>
 * </ol>
 * The 6-hourly scheduled run (ReorderScheduler) still sweeps everything as a safety net. Both
 * paths take the same lock, so they never raise duplicate requests for the same shortfall.
 */
@Component
@Slf4j
public class ReorderAutomation {

    private final ReorderEvaluationService reorderEvaluationService;
    private final StockRequestService stockRequestService;
    private final RestockNotifier restockNotifier;
    private final TaskExecutor executor;
    private final boolean realtimeEnabled;
    private final boolean autoGenerateStockRequests;
    private final ReentrantLock lock = new ReentrantLock();

    public ReorderAutomation(ReorderEvaluationService reorderEvaluationService,
                             StockRequestService stockRequestService,
                             RestockNotifier restockNotifier,
                             @Qualifier("reorderExecutor") TaskExecutor executor,
                             @Value("${app.reorder.realtime-enabled:true}") boolean realtimeEnabled,
                             @Value("${app.stock-requests.auto-generate:true}") boolean autoGenerateStockRequests) {
        this.reorderEvaluationService = reorderEvaluationService;
        this.stockRequestService = stockRequestService;
        this.restockNotifier = restockNotifier;
        this.executor = executor;
        this.realtimeEnabled = realtimeEnabled;
        this.autoGenerateStockRequests = autoGenerateStockRequests;
    }

    // After commit only: a sale that rolls back must not raise a request or send an alert.
    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT, fallbackExecution = true)
    public void onStockLevelChanged(StockLevelChangedEvent event) {
        if (!realtimeEnabled) return;
        if (!event.ranOut() && !event.concernsReorderLevel()) return;
        executor.execute(() -> react(event));
    }

    /** Full sweep of every product and warehouse — the scheduled safety net. */
    public void runFullCycle() {
        lock.lock();
        try {
            ReorderRefreshResultDto result = reorderEvaluationService.runEvaluation();
            log.info("Reorder evaluation: {} evaluated, {} created, {} updated, {} auto-resolved",
                    result.evaluated(), result.created(), result.updated(), result.resolved());
            generateRequests();
        } finally {
            lock.unlock();
        }
    }

    /** "Refresh" on the Reorders page: re-check everything now, under the same lock as the automation. */
    public ReorderRefreshResultDto evaluateAllNow() {
        lock.lock();
        try {
            return reorderEvaluationService.runEvaluation();
        } finally {
            lock.unlock();
        }
    }

    /** "Generate" on the Stock Requests page, under the same lock as the automation. */
    public StockRequestGenerationResultDto generateRequestsNow() {
        lock.lock();
        try {
            return stockRequestService.generateFromSuggestions();
        } finally {
            lock.unlock();
        }
    }

    private void react(StockLevelChangedEvent event) {
        lock.lock();
        try {
            if (event.ranOut()) {
                restockNotifier.outOfStock(event.productId(), event.warehouseId());
            }
            if (event.concernsReorderLevel()) {
                var outcome = reorderEvaluationService.evaluateOne(event.productId(), event.warehouseId());
                if (outcome == ReorderEvaluationService.Outcome.CREATED || outcome == ReorderEvaluationService.Outcome.UPDATED) {
                    generateRequests();
                }
            }
        } catch (Exception e) {
            // Never lose the stock movement over this; the scheduled sweep will catch up.
            log.warn("Reorder automation failed for product {} in warehouse {}: {}",
                    event.productId(), event.warehouseId(), e.getMessage(), e);
        } finally {
            lock.unlock();
        }
    }

    private void generateRequests() {
        if (!autoGenerateStockRequests) return;
        StockRequestGenerationResultDto generated = stockRequestService.generateFromSuggestions();
        if (generated.requestsCreated() > 0) {
            log.info("Auto-generated {} stock request(s) with {} line(s): {}",
                    generated.requestsCreated(), generated.linesCreated(), generated.requestNumbers());
        }
    }
}

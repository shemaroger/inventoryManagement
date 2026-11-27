package com.company.tai.watchdog.dto;

import java.time.Instant;
import java.util.List;

public record HealthSummaryDto(long open, long critical, long warning, long info, long dismissed,
                               Instant lastRunAt, String lastRunTrigger, List<CheckStatus> checks) {
    // status: OK, ISSUES, ERROR or NOT_RUN
    public record CheckStatus(String code, String name, String description, String status, String error, long openAlerts) {}
}

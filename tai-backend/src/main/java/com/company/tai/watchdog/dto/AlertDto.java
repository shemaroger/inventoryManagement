package com.company.tai.watchdog.dto;

import com.company.tai.watchdog.entity.AlertSeverity;
import com.company.tai.watchdog.entity.AlertStatus;

import java.math.BigDecimal;
import java.time.Instant;

public record AlertDto(Long id, String checkCode, String checkName, AlertSeverity severity, String title, String details,
                       BigDecimal amount, String link, AlertStatus status, int timesDetected, Instant firstDetectedAt,
                       Instant lastDetectedAt, Instant resolvedAt, Instant dismissedAt, String dismissedByName, String dismissReason) {}

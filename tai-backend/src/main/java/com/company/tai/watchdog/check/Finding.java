package com.company.tai.watchdog.check;

import com.company.tai.watchdog.entity.AlertSeverity;

import java.math.BigDecimal;

/**
 * One problem a check found. {@code subject} tells apart several problems of the same check
 * (e.g. the sale id); empty when the check is about the books as a whole.
 */
public record Finding(String subject, AlertSeverity severity, String title, String details, BigDecimal amount, String link) {}

package com.company.tai.reports.catalog;

import java.math.BigDecimal;

// A figure shown as a card above the report. previous: the same figure for the period of the
// same length just before (null when the report has no period). goodWhenUp: whether a rise is
// good news (sales) or bad (money owed, damage).
public record ReportHighlight(String key, String label, String type, BigDecimal value, BigDecimal previous, boolean goodWhenUp) {}

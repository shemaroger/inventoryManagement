package com.company.tai.reports.catalog;

import java.util.List;

// How to chart the rows: one bar or line per series, along xKey. limit: only the first rows.
public record ReportChart(String type, String xKey, List<Series> series, Integer limit) {
    public record Series(String key, String label) {}
}

package com.company.tai.reports.catalog;

import java.time.LocalDate;
import java.util.List;
import java.util.Map;

// A report's result. Rows are keyed by column key; a row may carry "_link" (where clicking it
// goes). totals has a value for each column whose `total` is set (and any worked-out ratio).
public record ReportTableDto(
        String key,
        String title,
        LocalDate from,
        LocalDate to,
        List<ReportColumn> columns,
        List<Map<String, Object>> rows,
        Map<String, Object> totals,
        ReportChart chart,
        List<String> notes,
        List<ReportHighlight> highlights,
        LocalDate previousFrom,
        LocalDate previousTo
) {}

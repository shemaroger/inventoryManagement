package com.company.tai.reports.catalog;

import java.util.List;

// What a report is, before it's run. filters: which of the standard filters apply
// (period, warehouse, branch, customer, seller, product, category, supplier, method, account,
// paymentType, movementType, groupBy, source, year, onlyLow, status). period: the default — TODAY,
// THIS_MONTH, THIS_YEAR, or NONE for a picture of right now.
public record ReportDefinition(
        String key,
        String group,
        String title,
        String description,
        String permission,
        List<String> filters,
        String period
) {}

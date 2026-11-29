package com.company.tai.reports.catalog;

// One column of a report table. type: TEXT, DATE, MONEY, QTY, INT, PERCENT. total: summed in the
// totals row.
public record ReportColumn(String key, String label, String type, boolean total) {

    static ReportColumn text(String key, String label) { return new ReportColumn(key, label, "TEXT", false); }
    static ReportColumn date(String key, String label) { return new ReportColumn(key, label, "DATE", false); }
    static ReportColumn money(String key, String label) { return new ReportColumn(key, label, "MONEY", true); }
    static ReportColumn moneyNoTotal(String key, String label) { return new ReportColumn(key, label, "MONEY", false); }
    static ReportColumn qty(String key, String label) { return new ReportColumn(key, label, "QTY", true); }
    static ReportColumn qtyNoTotal(String key, String label) { return new ReportColumn(key, label, "QTY", false); }
    static ReportColumn count(String key, String label) { return new ReportColumn(key, label, "INT", true); }
    static ReportColumn countNoTotal(String key, String label) { return new ReportColumn(key, label, "INT", false); }
    static ReportColumn percent(String key, String label) { return new ReportColumn(key, label, "PERCENT", false); }
}

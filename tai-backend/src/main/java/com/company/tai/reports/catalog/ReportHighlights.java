package com.company.tai.reports.catalog;

import java.util.List;
import java.util.Map;

// Which totals each report shows as cards. "_count" is the number of lines, with its own label.
// A leading "-" means a rise is bad news (costs, money owed, losses).
final class ReportHighlights {

    private ReportHighlights() {}

    record Spec(String key, String countLabel, boolean goodWhenUp) {}

    private static Spec up(String key) { return new Spec(key, null, true); }
    private static Spec down(String key) { return new Spec(key, null, false); }
    private static Spec count(String label) { return new Spec("_count", label, true); }
    private static Spec countDown(String label) { return new Spec("_count", label, false); }

    static final Map<String, List<Spec>> BY_REPORT = Map.ofEntries(
            Map.entry("sales-history", List.of(count("Sales"), up("total"), up("profit"), up("margin"))),
            Map.entry("sales-by-day", List.of(up("sales"), up("total"), up("profit"), up("margin"))),
            Map.entry("items-sold", List.of(count("Products sold"), up("sales"), up("profit"), up("margin"))),
            Map.entry("sales-by-category", List.of(count("Categories"), up("sales"), up("profit"), up("margin"))),
            Map.entry("sales-by-customer", List.of(count("Customers who bought"), up("total"), up("profit"), down("owes_now"))),
            Map.entry("sales-by-seller", List.of(up("sales"), up("total"), up("profit"), down("below_margin"))),
            Map.entry("sales-by-branch", List.of(up("sales"), up("total"), up("profit"), up("margin"))),
            Map.entry("credit-sales", List.of(count("Credit sales"), up("total"), up("paid"), down("balance"))),
            Map.entry("quotations", List.of(count("Open"), up("total"), up("profit"))),
            Map.entry("sales-returns", List.of(countDown("Returns"), down("total"), down("credited"), down("refunded"))),
            Map.entry("cancelled-sales", List.of(countDown("Cancelled or reversed"), down("total"))),
            Map.entry("price-approvals", List.of(countDown("Approvals"), up("total"), up("profit"), up("margin"))),
            Map.entry("stock-on-hand", List.of(count("Stock lines"), up("value"), up("sell_value"))),
            Map.entry("stock-summary", List.of(up("received"), up("sold"), down("damaged"), up("closing_value"))),
            Map.entry("stock-movements", List.of(count("Movements"), up("qty_in"), up("qty_out"))),
            Map.entry("dead-stock", List.of(count("Products in stock"), down("value"))),
            Map.entry("turnover", List.of(count("Products"))),
            Map.entry("purchases", List.of(count("Orders"), up("received"), up("paid"), down("owed"))),
            Map.entry("goods-received", List.of(count("Lines received"), up("value"))),
            Map.entry("purchases-by-supplier", List.of(count("Suppliers"), up("received"), up("paid"), down("owed_now"))),
            Map.entry("purchases-by-product", List.of(count("Products bought"), up("value"))),
            Map.entry("money-received", List.of(count("Payments"), up("amount"))),
            Map.entry("money-paid", List.of(countDown("Payments"), down("amount"))),
            Map.entry("cash-book", List.of(up("money_in"), down("money_out"), up("net"))),
            Map.entry("debtors", List.of(countDown("Customers owing"), down("owed"), down("d61_90"), down("d90"))),
            Map.entry("creditors", List.of(countDown("Suppliers owed"), down("owed"), down("d61_90"), down("d90"))),
            Map.entry("customer-payments", List.of(count("Payments"), up("amount"))),
            Map.entry("supplier-payments", List.of(count("Payments"), down("amount"))),
            Map.entry("sales-trend", List.of(up("sales"), up("total"), up("profit"), up("margin"))),
            Map.entry("sales-comparison", List.of(up("this_year"), up("last_year"), up("change"), up("change_percent"))),
            Map.entry("purchase-trend", List.of(up("deliveries"), up("value"), up("total"))),
            Map.entry("purchase-comparison", List.of(up("this_year"), up("last_year"), up("change"))),
            Map.entry("sales-targets", List.of(up("target"), up("actual"), up("achieved")))
    );
}

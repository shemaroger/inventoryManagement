package com.company.tai.reports.catalog;

import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;

// Every report Tai offers, by menu group. The financial statements (P&L, balance sheet, cash
// flow, VAT, business report, daily records) and the expense report have their own pages and
// are not repeated here.
public final class ReportCatalog {

    private ReportCatalog() {}

    public static final String SALES = "Sales reports";
    public static final String STOCK = "Stock & purchase reports";
    public static final String MONEY = "Money reports";
    public static final String PERFORMANCE = "Performance";

    private static final String VIEW = "REPORT_VIEW";
    private static final String FINANCE = "FINANCIAL_REPORT_VIEW";

    private static List<String> f(String... filters) {
        return List.of(filters);
    }

    public static final List<ReportDefinition> ALL = List.of(
            // ---------- Sales ----------
            new ReportDefinition("sales-history", SALES, "Sales history",
                    "Every completed sale with its amounts, profit and who sold it.", VIEW,
                    f("period", "branch", "warehouse", "customer", "seller", "product", "paymentType"), "THIS_MONTH"),
            new ReportDefinition("sales-by-day", SALES, "Daily sales",
                    "Sales day by day: how many, cash or credit, and the profit made.", VIEW,
                    f("period", "branch", "warehouse", "seller"), "THIS_MONTH"),
            new ReportDefinition("items-sold", SALES, "Items sold & best sellers",
                    "Each product sold: quantity, sales, cost and profit — best sellers first.", VIEW,
                    f("period", "branch", "warehouse", "category", "customer", "seller"), "THIS_MONTH"),
            new ReportDefinition("sales-by-category", SALES, "Sales by category",
                    "Sales and profit per product category.", VIEW,
                    f("period", "branch", "warehouse", "seller"), "THIS_MONTH"),
            new ReportDefinition("sales-by-customer", SALES, "Sales by customer",
                    "What each customer bought, the profit on it and what they owe now.", VIEW,
                    f("period", "branch", "warehouse", "seller"), "THIS_MONTH"),
            new ReportDefinition("sales-by-seller", SALES, "Salesperson performance",
                    "Sales, profit and below-margin approvals per salesperson.", VIEW,
                    f("period", "branch", "warehouse"), "THIS_MONTH"),
            new ReportDefinition("sales-by-branch", SALES, "Sales by branch",
                    "Sales and profit per branch and warehouse.", VIEW,
                    f("period"), "THIS_MONTH"),
            new ReportDefinition("credit-sales", SALES, "Credit sales",
                    "Sales on account: what was paid, credited and is still owed on each.", VIEW,
                    f("period", "branch", "warehouse", "customer", "seller", "status"), "THIS_MONTH"),
            new ReportDefinition("quotations", SALES, "Open quotations & orders",
                    "Quotations and confirmed orders not completed yet, oldest first.", VIEW,
                    f("period", "branch", "warehouse", "customer", "seller"), "THIS_YEAR"),
            new ReportDefinition("sales-returns", SALES, "Customer returns",
                    "Goods brought back: credited to the account or refunded.", VIEW,
                    f("period", "customer"), "THIS_MONTH"),
            new ReportDefinition("cancelled-sales", SALES, "Cancelled & reversed sales",
                    "Quotations cancelled and completed sales reversed, with who and why.", VIEW,
                    f("period", "branch", "warehouse", "customer", "seller"), "THIS_MONTH"),
            new ReportDefinition("price-approvals", SALES, "Below-margin approvals",
                    "Sales allowed below the minimum margin: who sold, who approved and why.", VIEW,
                    f("period", "branch", "warehouse", "seller"), "THIS_MONTH"),

            // ---------- Stock & purchases ----------
            new ReportDefinition("stock-on-hand", STOCK, "Stock on hand",
                    "What is in each store now, and what it is worth at cost and selling price.", VIEW,
                    f("branch", "warehouse", "category", "onlyLow"), "NONE"),
            new ReportDefinition("stock-summary", STOCK, "Stock movement summary",
                    "For each product: opening stock, received, sold, returned, damaged, moved and closing stock.", VIEW,
                    f("period", "warehouse", "category", "product"), "THIS_MONTH"),
            new ReportDefinition("stock-movements", STOCK, "Item movements",
                    "Every stock movement, one line each: receipts, sales, transfers, returns, damage and counts.", VIEW,
                    f("period", "warehouse", "product", "movementType"), "THIS_MONTH"),
            new ReportDefinition("dead-stock", STOCK, "Slow & dead stock",
                    "Stock that isn't selling: how long since each item last sold.", VIEW,
                    f("period", "warehouse", "category"), "THIS_YEAR"),
            new ReportDefinition("turnover", STOCK, "Inventory turnover",
                    "How fast each product sells compared with the stock kept.", VIEW,
                    f("period", "warehouse", "category"), "THIS_YEAR"),
            new ReportDefinition("purchases", STOCK, "Purchase orders",
                    "Every purchase order: received, paid, returned and still owed.", VIEW,
                    f("period", "warehouse", "supplier", "paymentType"), "THIS_MONTH"),
            new ReportDefinition("goods-received", STOCK, "Goods received",
                    "Each delivery received into stock, line by line.", VIEW,
                    f("period", "warehouse", "supplier", "product"), "THIS_MONTH"),
            new ReportDefinition("purchases-by-supplier", STOCK, "Purchases by supplier",
                    "What was bought from each supplier, paid and still owed.", VIEW,
                    f("period", "warehouse"), "THIS_YEAR"),
            new ReportDefinition("purchases-by-product", STOCK, "Purchases by product",
                    "Quantities bought per product, at what cost and from how many suppliers.", VIEW,
                    f("period", "warehouse", "supplier", "category"), "THIS_YEAR"),

            // ---------- Money ----------
            new ReportDefinition("money-received", MONEY, "Money received",
                    "Every payment received: cash sales, payments on account and supplier refunds.", FINANCE,
                    f("period", "method", "account", "customer", "source"), "THIS_MONTH"),
            new ReportDefinition("money-paid", MONEY, "Money paid out",
                    "Every payment made: expenses, suppliers, cash purchases and customer refunds.", FINANCE,
                    f("period", "method", "account", "supplier", "source"), "THIS_MONTH"),
            new ReportDefinition("cash-book", MONEY, "Cashbox & accounts",
                    "Money in and out of the cash drawer and each mobile money number and bank account.", FINANCE,
                    f("period", "method"), "THIS_MONTH"),
            new ReportDefinition("debtors", MONEY, "Debtors (who owes you)",
                    "Customers' unpaid invoices, by how old they are.", FINANCE,
                    f("customer", "branch", "warehouse"), "NONE"),
            new ReportDefinition("creditors", MONEY, "Creditors (who you owe)",
                    "Unpaid supplier invoices, by how old they are.", FINANCE,
                    f("supplier"), "NONE"),
            new ReportDefinition("customer-payments", MONEY, "Payments on account",
                    "Customers paying off what they owe, including part payments taken with a sale.", FINANCE,
                    f("period", "customer", "method", "account"), "THIS_MONTH"),
            new ReportDefinition("supplier-payments", MONEY, "Supplier payments",
                    "Payments made to suppliers against their purchase orders.", FINANCE,
                    f("period", "supplier", "method", "account"), "THIS_MONTH"),

            // ---------- Performance ----------
            new ReportDefinition("sales-trend", PERFORMANCE, "Sales over time",
                    "Sales and profit by day, week or month.", VIEW,
                    f("period", "groupBy", "branch", "warehouse", "seller"), "THIS_YEAR"),
            new ReportDefinition("sales-comparison", PERFORMANCE, "Sales: this year vs last year",
                    "Month by month, compared with the same month a year before.", VIEW,
                    f("year", "branch", "warehouse", "seller"), "NONE"),
            new ReportDefinition("purchase-trend", PERFORMANCE, "Purchases over time",
                    "Goods received by day, week or month.", VIEW,
                    f("period", "groupBy", "warehouse", "supplier"), "THIS_YEAR"),
            new ReportDefinition("purchase-comparison", PERFORMANCE, "Purchases: this year vs last year",
                    "Goods received month by month, compared with a year before.", VIEW,
                    f("year", "warehouse", "supplier"), "NONE"),
            new ReportDefinition("sales-targets", PERFORMANCE, "Sales targets",
                    "Each month's target against what was actually sold — for the business and each salesperson.", VIEW,
                    f("year", "seller"), "NONE")
    );

    public static final Map<String, ReportDefinition> BY_KEY = ALL.stream()
            .collect(Collectors.toMap(ReportDefinition::key, Function.identity()));
}

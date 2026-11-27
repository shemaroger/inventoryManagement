package com.company.tai.watchdog.check;

import com.company.tai.asset.service.FixedAssetService;
import com.company.tai.expense.service.RecurringExpenseService;
import com.company.tai.watchdog.entity.AlertSeverity;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.text.DecimalFormat;
import java.time.LocalDate;
import java.time.YearMonth;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;

import static com.company.tai.watchdog.entity.AlertSeverity.*;

/**
 * Everything the watchdog checks. Each check is read-only and compares two things that must
 * agree — the journal against itself, the control accounts against the records behind them
 * (customers, suppliers, stock, the asset register), source documents against their postings —
 * or looks for patterns that usually mean a mistake (duplicates, unusual amounts, overdue work).
 */
@Component
@RequiredArgsConstructor
public class AccountingChecks {

    // Differences smaller than this are rounding, not problems.
    private static final BigDecimal TOLERANCE = new BigDecimal("1.00");

    private final JdbcTemplate jdbc;
    private final FixedAssetService fixedAssetService;
    private final RecurringExpenseService recurringExpenseService;

    public List<AccountingCheck> all() {
        return List.of(
                new AccountingCheck("UNBALANCED_ENTRY", "Every entry balances",
                        "Each journal entry's debits equal its credits.", this::unbalancedEntries),
                new AccountingCheck("TRIAL_BALANCE", "Books balance overall",
                        "All debits in the ledger equal all credits.", this::trialBalance),
                new AccountingCheck("NEGATIVE_CASH", "Cash isn't below zero",
                        "The Cash account can't hold less than nothing.", this::negativeCash),
                new AccountingCheck("NEGATIVE_BANK", "Bank isn't overdrawn",
                        "The Bank account is not below zero.", this::negativeBank),
                new AccountingCheck("AR_CONTROL", "Customer balances agree",
                        "What customers owe in total equals the Accounts Receivable account.", this::receivables),
                new AccountingCheck("AP_CONTROL", "Supplier balances agree",
                        "What is owed on credit purchase orders equals the Accounts Payable account.", this::payables),
                new AccountingCheck("INVENTORY_VALUE", "Stock value agrees",
                        "Stock on hand at cost price equals the Inventory account.", this::inventory),
                new AccountingCheck("SALE_NOT_POSTED", "Every sale is in the books",
                        "Each completed sale has its accounting entry.", this::salesNotPosted),
                new AccountingCheck("RETURN_NOT_POSTED", "Every return is in the books",
                        "Each customer and supplier return has its accounting entry.", this::returnsNotPosted),
                new AccountingCheck("EXPENSE_NOT_POSTED", "Every expense is in the books",
                        "Each expense has an entry for its exact amount; each voided one was reversed.", this::expensesNotPosted),
                new AccountingCheck("ASSET_REGISTER", "Fixed assets agree",
                        "The asset register's cost and depreciation equal the Fixed Assets and Accumulated Depreciation accounts.", this::assetRegister),
                new AccountingCheck("DEPRECIATION_PENDING", "Depreciation is up to date",
                        "Last month's depreciation has been posted.", this::depreciationPending),
                new AccountingCheck("CLOSED_PERIOD_POSTING", "Closed months stay closed",
                        "Nothing was posted into a month after it was closed.", this::closedPeriodPostings),
                new AccountingCheck("RECURRING_OVERDUE", "Regular expenses are recorded",
                        "No regular expense has been waiting more than 3 days.", this::recurringOverdue),
                new AccountingCheck("DUPLICATE_EXPENSE", "No double-entered expenses",
                        "No two expenses share the same date, category, amount and payee.", this::duplicateExpenses),
                new AccountingCheck("UNUSUAL_EXPENSE", "Expense amounts look normal",
                        "No recent one-off expense is more than 3 times what its category usually costs (regular expenses are expected amounts).", this::unusualExpenses),
                new AccountingCheck("STALE_UNRECONCILED", "Bank is being reconciled",
                        "No bank line older than 45 days is still unchecked against a statement.", this::staleUnreconciled));
    }

    // ── The journal itself ─────────────────────────────────────────────────

    private List<Finding> unbalancedEntries() {
        return jdbc.query("""
                SELECT e.id, e.entry_date, e.description, SUM(l.debit_amount) - SUM(l.credit_amount) AS diff
                FROM journal_entries e JOIN journal_entry_lines l ON l.journal_entry_id = e.id
                GROUP BY e.id, e.entry_date, e.description HAVING SUM(l.debit_amount) <> SUM(l.credit_amount)
                """, (rs, i) -> new Finding(rs.getString("id"), CRITICAL,
                "Journal entry #" + rs.getLong("id") + " doesn't balance",
                "“" + rs.getString("description") + "” (" + rs.getDate("entry_date") + ") has debits and credits " + money(rs.getBigDecimal("diff").abs())
                        + " apart. Every entry must balance — reports built on it are wrong until it's corrected.",
                rs.getBigDecimal("diff"), "/journal-entries?entry=" + rs.getLong("id")));
    }

    private List<Finding> trialBalance() {
        BigDecimal diff = jdbc.queryForObject("SELECT COALESCE(SUM(debit_amount) - SUM(credit_amount), 0) FROM journal_entry_lines", BigDecimal.class);
        if (diff.abs().compareTo(new BigDecimal("0.01")) < 0) return List.of();
        return List.of(new Finding("", CRITICAL, "The books don't balance",
                "All debits and all credits in the ledger are " + money(diff.abs()) + " apart. The Balance Sheet won't balance until this is found.",
                diff, "/journal-entries"));
    }

    // ── Money accounts ─────────────────────────────────────────────────────

    private List<Finding> negativeCash() {
        BigDecimal cash = balance("1000");
        if (cash.signum() >= 0) return List.of();
        return List.of(new Finding("", CRITICAL, "Cash is below zero: " + money(cash),
                "The Cash account says the business has " + money(cash) + " in cash, which is impossible. Usually: opening balances "
                        + "(the cash and capital the business started with) were never recorded, or payments made by bank or "
                        + "mobile money were recorded as cash. Open the Cash ledger to see which entries took it below zero.",
                cash, ledgerLink("1000")));
    }

    private List<Finding> negativeBank() {
        BigDecimal bank = balance("1010");
        if (bank.signum() >= 0) return List.of();
        return List.of(new Finding("", WARNING, "Bank is overdrawn: " + money(bank),
                "The Bank account is below zero. If the bank hasn't actually given an overdraft, money received by bank or "
                        + "mobile money is probably missing, or a payment was recorded twice.",
                bank, ledgerLink("1010")));
    }

    // ── Control accounts against the records behind them ───────────────────

    private List<Finding> receivables() {
        BigDecimal ledger = balance("1100");
        BigDecimal customers = jdbc.queryForObject("SELECT COALESCE(SUM(current_balance), 0) FROM customers", BigDecimal.class);
        BigDecimal diff = ledger.subtract(customers);
        if (diff.abs().compareTo(TOLERANCE) <= 0) return List.of();
        return List.of(new Finding("", WARNING, "Customer balances are " + money(diff.abs()) + " off the books",
                "Accounts Receivable shows " + money(ledger) + " owed by customers, but the customers' own balances add up to "
                        + money(customers) + ". A payment, return or sale changed one side without the other — compare the "
                        + "Accounts Receivable ledger with the customer statements.",
                diff, ledgerLink("1100")));
    }

    private List<Finding> payables() {
        BigDecimal ledger = balance("2000").negate(); // credit-normal
        BigDecimal owed = jdbc.queryForObject("""
                WITH po AS (
                    SELECT p.id, COALESCE((SELECT SUM(quantity_received * unit_cost) FROM purchase_order_lines WHERE purchase_order_id = p.id), 0) AS received
                    FROM purchase_orders p WHERE p.payment_type = 'CREDIT')
                SELECT COALESCE((SELECT SUM(received + ROUND(received * 0.18, 2)) FROM po), 0)
                     - COALESCE((SELECT SUM(amount) FROM supplier_payments WHERE purchase_order_id IS NULL OR purchase_order_id IN (SELECT id FROM po)), 0)
                     - COALESCE((SELECT SUM(total_amount) FROM purchase_returns WHERE refund_method = 'ACCOUNT_CREDIT'), 0)
                """, BigDecimal.class);
        BigDecimal diff = ledger.subtract(owed);
        if (diff.abs().compareTo(TOLERANCE) <= 0) return List.of();
        return List.of(new Finding("", WARNING, "Supplier balances are " + money(diff.abs()) + " off the books",
                "Accounts Payable shows " + money(ledger) + " owed to suppliers, but the credit purchase orders (goods received plus VAT, "
                        + "less payments and returns) add up to " + money(owed) + ". A supplier payment may have been posted by hand "
                        + "without being recorded against its purchase order, or the other way round.",
                diff, ledgerLink("2000")));
    }

    private List<Finding> inventory() {
        BigDecimal ledger = balance("1200");
        BigDecimal stock = jdbc.queryForObject("SELECT COALESCE(SUM(s.quantity * p.cost_price), 0) FROM stock_items s JOIN products p ON p.id = s.product_id", BigDecimal.class)
                .setScale(2, RoundingMode.HALF_UP);
        BigDecimal diff = ledger.subtract(stock);
        // Some drift is normal when cost prices change; flag it once it's material.
        BigDecimal threshold = new BigDecimal("1000").max(stock.abs().multiply(new BigDecimal("0.005")));
        if (diff.abs().compareTo(threshold) <= 0) return List.of();
        return List.of(new Finding("", WARNING, "Stock value is " + money(diff.abs()) + " off the books",
                "Stock on hand at today's cost prices is worth " + money(stock) + ", but the Inventory account shows " + money(ledger)
                        + ". The usual cause is a product's cost price being changed after the stock was bought — the account keeps "
                        + "the old value. A stock count that wasn't recorded as a recount adjustment also does it.",
                diff, ledgerLink("1200")));
    }

    // ── Source documents against their postings ────────────────────────────

    private List<Finding> salesNotPosted() {
        return jdbc.query("""
                SELECT s.id, s.invoice_number, s.invoice_date FROM sales s
                WHERE s.status IN ('COMPLETED', 'REVERSED')
                  AND NOT EXISTS (SELECT 1 FROM journal_entries e WHERE e.source_type = 'SALE' AND e.source_id = s.id)
                """, (rs, i) -> new Finding(rs.getString("id"), CRITICAL,
                "Sale #" + rs.getLong("id") + (rs.getString("invoice_number") != null ? " (" + rs.getString("invoice_number") + ")" : "") + " isn't in the books",
                "This sale is completed but has no accounting entry, so its revenue, VAT, cost of goods and the money received are "
                        + "missing from every report. Ask an accountant to post it by hand, or reverse and redo the sale.",
                null, "/sales/" + rs.getLong("id")));
    }

    private List<Finding> returnsNotPosted() {
        List<Finding> out = new ArrayList<>(jdbc.query("""
                SELECT r.id, r.return_number FROM sales_returns r
                WHERE NOT EXISTS (SELECT 1 FROM journal_entries e WHERE e.source_type = 'SALES_RETURN' AND e.source_id = r.id)
                """, (rs, i) -> new Finding("S" + rs.getLong("id"), CRITICAL, "Customer return " + rs.getString("return_number") + " isn't in the books",
                "The credit note exists but no accounting entry was posted for it.", null, "/returns")));
        out.addAll(jdbc.query("""
                SELECT r.id, r.return_number FROM purchase_returns r
                WHERE NOT EXISTS (SELECT 1 FROM journal_entries e WHERE e.source_type = 'PURCHASE_RETURN' AND e.source_id = r.id)
                """, (rs, i) -> new Finding("P" + rs.getLong("id"), CRITICAL, "Supplier return " + rs.getString("return_number") + " isn't in the books",
                "The debit note exists but no accounting entry was posted for it.", null, "/returns")));
        return out;
    }

    private List<Finding> expensesNotPosted() {
        return jdbc.query("""
                SELECT x.id, x.expense_number, x.status, x.amount,
                       (SELECT COALESCE(SUM(l.credit_amount), 0) FROM journal_entry_lines l WHERE l.journal_entry_id = x.journal_entry_id) AS posted,
                       EXISTS (SELECT 1 FROM journal_entries r WHERE r.reverses_entry_id = x.journal_entry_id) AS reversed
                FROM expenses x
                WHERE (x.status = 'RECORDED' AND (x.journal_entry_id IS NULL
                         OR x.amount <> (SELECT COALESCE(SUM(l.credit_amount), 0) FROM journal_entry_lines l WHERE l.journal_entry_id = x.journal_entry_id)
                         OR EXISTS (SELECT 1 FROM journal_entries r WHERE r.reverses_entry_id = x.journal_entry_id)))
                   OR (x.status = 'VOIDED' AND x.journal_entry_id IS NOT NULL
                         AND NOT EXISTS (SELECT 1 FROM journal_entries r WHERE r.reverses_entry_id = x.journal_entry_id))
                """, (rs, i) -> {
            String number = rs.getString("expense_number");
            String why = "VOIDED".equals(rs.getString("status")) ? "is voided but its accounting entry was never reversed"
                    : rs.getBoolean("reversed") ? "is still recorded although its accounting entry was reversed"
                    : rs.getBigDecimal("posted").signum() == 0 ? "has no accounting entry"
                    : "was posted for " + money(rs.getBigDecimal("posted")) + " instead of " + money(rs.getBigDecimal("amount"));
            return new Finding(rs.getString("id"), CRITICAL, "Expense " + number + " doesn't match the books",
                    "Expense " + number + " " + why + ".", rs.getBigDecimal("amount"), "/expenses");
        });
    }

    private List<Finding> assetRegister() {
        List<Finding> out = new ArrayList<>();
        BigDecimal ledgerCost = balance("1500");
        BigDecimal registerCost = jdbc.queryForObject("SELECT COALESCE(SUM(amount_paid - vat_amount), 0) FROM fixed_assets WHERE status = 'IN_USE'", BigDecimal.class);
        if (ledgerCost.subtract(registerCost).abs().compareTo(TOLERANCE) > 0) {
            out.add(new Finding("COST", WARNING, "Fixed assets are " + money(ledgerCost.subtract(registerCost).abs()) + " off the register",
                    "The Fixed Assets account shows " + money(ledgerCost) + " but the assets in use on the register cost " + money(registerCost)
                            + ". Something was posted to account 1500 by hand instead of being registered on the Fixed Assets page.",
                    ledgerCost.subtract(registerCost), ledgerLink("1500")));
        }
        BigDecimal ledgerDep = balance("1510").negate();
        BigDecimal registerDep = jdbc.queryForObject("""
                SELECT COALESCE(SUM(a.opening_depreciation + COALESCE((SELECT SUM(d.amount) FROM fixed_asset_depreciation d WHERE d.asset_id = a.id), 0)), 0)
                FROM fixed_assets a WHERE a.status = 'IN_USE'
                """, BigDecimal.class);
        if (ledgerDep.subtract(registerDep).abs().compareTo(TOLERANCE) > 0) {
            out.add(new Finding("DEPRECIATION", WARNING, "Accumulated depreciation is " + money(ledgerDep.subtract(registerDep).abs()) + " off the register",
                    "Accumulated Depreciation shows " + money(ledgerDep) + " but the register has charged " + money(registerDep)
                            + " on assets in use. Something was posted to account 1510 by hand.",
                    ledgerDep.subtract(registerDep), ledgerLink("1510")));
        }
        return out;
    }

    private List<Finding> depreciationPending() {
        YearMonth last = YearMonth.now().minusMonths(1);
        // The automatic run happens early on the 1st; give it the day.
        if (LocalDate.now().getDayOfMonth() == 1) return List.of();
        var preview = fixedAssetService.preview(last);
        if (preview.total().signum() <= 0) return List.of();
        String month = last.format(DateTimeFormatter.ofPattern("MMMM yyyy", Locale.ENGLISH));
        return List.of(new Finding(last.toString(), WARNING, "Depreciation for " + month + " isn't posted",
                preview.assets() + " asset(s) should be depreciated by " + money(preview.total()) + " for " + month
                        + ". Until it's posted that month's profit is overstated. Use “Post it now” on the Fixed Assets page.",
                preview.total(), "/fixed-assets"));
    }

    private List<Finding> closedPeriodPostings() {
        return jdbc.query("""
                WITH closes AS (SELECT entry_date, created_at FROM journal_entries WHERE source_type = 'CLOSING')
                SELECT e.id, e.entry_date, e.description, e.created_at FROM journal_entries e
                WHERE e.source_type <> 'CLOSING'
                  AND EXISTS (SELECT 1 FROM closes c WHERE e.entry_date <= c.entry_date AND e.created_at > c.created_at)
                """, (rs, i) -> new Finding(rs.getString("id"), CRITICAL,
                "Entry #" + rs.getLong("id") + " was posted into a closed month",
                "“" + rs.getString("description") + "” is dated " + rs.getDate("entry_date") + " but was entered after that month was closed, "
                        + "so the closed month's figures (and its closing into Retained Earnings) no longer match. Reverse it and post it in an open month.",
                null, "/journal-entries?entry=" + rs.getLong("id")));
    }

    // ── Patterns that usually mean a mistake ───────────────────────────────

    private List<Finding> recurringOverdue() {
        LocalDate cutoff = LocalDate.now().minusDays(3);
        var overdue = recurringExpenseService.due(LocalDate.now()).stream().filter(d -> d.dueDate().isBefore(cutoff)).toList();
        if (overdue.isEmpty()) return List.of();
        BigDecimal total = overdue.stream().map(d -> d.suggestedAmount()).reduce(BigDecimal.ZERO, BigDecimal::add);
        long names = overdue.stream().map(d -> d.name()).distinct().count();
        return List.of(new Finding("", WARNING, overdue.size() + " regular expense payment(s) not recorded",
                overdue.size() + " payment(s) of " + names + " regular expense(s), about " + money(total) + ", have been due for more than 3 days. "
                        + "If they were paid, expenses are understated; record them, or skip the ones that weren't paid.",
                total, "/expenses"));
    }

    private List<Finding> duplicateExpenses() {
        return jdbc.query("""
                SELECT x.expense_date, x.category_account_id, x.amount, LOWER(COALESCE(x.payee, '')) AS payee,
                       STRING_AGG(x.expense_number, ', ' ORDER BY x.id) AS numbers, MIN(a.name) AS category
                FROM expenses x JOIN accounts a ON a.id = x.category_account_id
                WHERE x.status = 'RECORDED' AND x.recurring_expense_id IS NULL
                GROUP BY x.expense_date, x.category_account_id, x.amount, LOWER(COALESCE(x.payee, ''))
                HAVING COUNT(*) > 1
                """, (rs, i) -> new Finding(rs.getDate("expense_date") + "|" + rs.getLong("category_account_id") + "|" + rs.getBigDecimal("amount").toPlainString() + "|" + rs.getString("payee"),
                WARNING, "Possible duplicate expenses: " + rs.getString("numbers"),
                rs.getString("numbers") + " are all " + money(rs.getBigDecimal("amount")) + " for " + rs.getString("category") + " on "
                        + rs.getDate("expense_date") + (rs.getString("payee").isEmpty() ? "" : " to " + rs.getString("payee"))
                        + ". If the same bill was entered twice, void the extra one; if they're genuinely separate, dismiss this alert.",
                rs.getBigDecimal("amount"), "/expenses"));
    }

    private List<Finding> unusualExpenses() {
        return jdbc.query("""
                SELECT x.id, x.expense_number, x.amount, x.description, a.name AS category, t.usual
                FROM expenses x JOIN accounts a ON a.id = x.category_account_id
                CROSS JOIN LATERAL (
                    SELECT PERCENTILE_CONT(0.5) WITHIN GROUP (ORDER BY p.amount) AS usual, COUNT(*) AS n
                    FROM expenses p
                    WHERE p.category_account_id = x.category_account_id AND p.status = 'RECORDED' AND p.id <> x.id
                      AND p.recurring_expense_id IS NULL
                      AND p.expense_date BETWEEN x.expense_date - 180 AND x.expense_date) t
                WHERE x.status = 'RECORDED' AND x.recurring_expense_id IS NULL
                  AND x.expense_date >= CURRENT_DATE - 30 AND t.n >= 5 AND x.amount > 3 * t.usual
                """, (rs, i) -> new Finding(rs.getString("id"), INFO,
                "Unusually large: " + rs.getString("expense_number") + " (" + money(rs.getBigDecimal("amount")) + ")",
                "“" + rs.getString("description") + "” is more than 3 times what " + rs.getString("category") + " usually costs (about "
                        + money(BigDecimal.valueOf(rs.getDouble("usual"))) + "). Check for a typing mistake (an extra zero?) — dismiss this if it's right.",
                rs.getBigDecimal("amount"), "/expenses"));
    }

    private List<Finding> staleUnreconciled() {
        Map<String, Object> row = jdbc.queryForMap("""
                SELECT COUNT(*) FILTER (WHERE NOT l.reconciled AND e.entry_date < CURRENT_DATE - 45) AS stale,
                       COALESCE(SUM(l.debit_amount - l.credit_amount) FILTER (WHERE NOT l.reconciled AND e.entry_date < CURRENT_DATE - 45), 0) AS amount,
                       COUNT(*) FILTER (WHERE l.reconciled) AS reconciled
                FROM journal_entry_lines l JOIN journal_entries e ON e.id = l.journal_entry_id JOIN accounts a ON a.id = l.account_id
                WHERE a.code = '1010'
                """);
        long stale = ((Number) row.get("stale")).longValue();
        if (stale == 0) return List.of();
        return List.of(new Finding("", INFO, stale + " bank line(s) older than 45 days not reconciled",
                "These Bank movements haven't been ticked off against a bank statement. Until they are, a missing or wrong bank "
                        + "transaction can go unnoticed. Use Bank Reconciliation with your latest statement.",
                (BigDecimal) row.get("amount"), "/cash/reconciliation"));
    }

    // ── Helpers ────────────────────────────────────────────────────────────

    // Debit minus credit on an account.
    private BigDecimal balance(String code) {
        return jdbc.queryForObject("""
                SELECT COALESCE(SUM(l.debit_amount - l.credit_amount), 0) FROM journal_entry_lines l
                JOIN accounts a ON a.id = l.account_id WHERE a.code = ?
                """, BigDecimal.class, code);
    }

    private String ledgerLink(String code) {
        List<Long> ids = jdbc.queryForList("SELECT id FROM accounts WHERE code = ?", Long.class, code);
        return ids.isEmpty() ? "/accounts" : "/accounts/" + ids.get(0) + "/ledger";
    }

    static String money(BigDecimal v) {
        return new DecimalFormat("#,##0.00").format(v == null ? BigDecimal.ZERO : v);
    }
}

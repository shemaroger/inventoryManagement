package com.company.tai.reports.catalog;

import com.company.tai.common.exception.BusinessRuleException;
import com.company.tai.common.exception.ResourceNotFoundException;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.*;

import static com.company.tai.reports.catalog.ReportColumn.*;

// Runs the reports in ReportCatalog straight against the database, read-only. Amounts follow the
// rest of Tai: a sale's value before VAT is Σ qty × price × (1 − discount); VAT is 18% of it,
// rounded once per sale; cost is the cost recorded on each sale line at completion.
@Service
@RequiredArgsConstructor
public class ReportCatalogService {

    private static final int MAX_ROWS = 5000;
    private static final long MAX_DAYS = 3 * 366;

    private final NamedParameterJdbcTemplate jdbc;

    // ---------- SQL pieces ----------

    private static final String NET = "(sl.quantity * sl.unit_price * (1 - sl.discount_percent / 100))";
    private static final String COST = "(sl.quantity * COALESCE(sl.unit_cost, p.cost_price))";
    // A stock movement as a signed quantity (a recount is stored as the signed difference).
    private static final String SIGNED = "(CASE WHEN a.adjustment_type IN ('INCREASE','TRANSFER_IN','RETURN_IN','RECOUNT') "
            + "THEN a.quantity ELSE -a.quantity END)";
    private static final String METHOD_LABEL = "CASE %s WHEN 'CASH' THEN 'Cash' WHEN 'MOBILE_MONEY' THEN 'Mobile money' "
            + "WHEN 'BANK_TRANSFER' THEN 'Bank transfer' WHEN 'ACCOUNT_CREDIT' THEN 'Credited to account' ELSE %s END";

    private static String methodLabel(String col) {
        return METHOD_LABEL.formatted(col, col);
    }

    // Where the money went or came from: the company number/account if one was chosen, else the method.
    private static String accountLabel(String methodCol, String accountAlias) {
        return "COALESCE(" + accountAlias + ".provider || ' · ' || " + accountAlias + ".account_number, CASE " + methodCol
                + " WHEN 'CASH' THEN 'Cash drawer' WHEN 'MOBILE_MONEY' THEN 'Mobile money (number not recorded)' "
                + "WHEN 'BANK_TRANSFER' THEN 'Bank (account not recorded)' ELSE " + methodCol + " END)";
    }

    /** Builds the WHERE clause and its parameters together. */
    private static final class Where {
        final List<String> parts = new ArrayList<>();
        final MapSqlParameterSource params;

        Where(MapSqlParameterSource params) {
            this.params = params;
        }

        Where add(boolean when, String sql) {
            if (when) parts.add(sql);
            return this;
        }

        String sql() {
            return parts.isEmpty() ? "TRUE" : String.join(" AND ", parts);
        }
    }

    private static MapSqlParameterSource params(ReportFilters f) {
        MapSqlParameterSource p = new MapSqlParameterSource();
        p.addValue("from", f.from()).addValue("to", f.to())
                .addValue("warehouseId", f.warehouseId()).addValue("branchId", f.branchId())
                .addValue("customerId", f.customerId()).addValue("sellerId", f.sellerId())
                .addValue("productId", f.productId()).addValue("categoryId", f.categoryId())
                .addValue("supplierId", f.supplierId()).addValue("method", f.method())
                .addValue("accountId", f.accountId()).addValue("paymentType", f.paymentType())
                .addValue("movementType", f.movementType());
        return p;
    }

    // Filters on a sale `s` (with its warehouse `w`), dated by `dateCol`.
    private static String saleFilters(ReportFilters f, MapSqlParameterSource p, String dateCol, boolean period) {
        return new Where(p)
                .add(period && f.from() != null, dateCol + " >= :from")
                .add(period && f.to() != null, dateCol + " <= :to")
                .add(f.warehouseId() != null, "s.warehouse_id = :warehouseId")
                .add(f.branchId() != null, "w.branch_id = :branchId")
                .add(f.customerId() != null, "s.customer_id = :customerId")
                .add(f.sellerId() != null, "s.created_by = :sellerId")
                .add(f.paymentType() != null, "s.payment_type = :paymentType")
                .add(f.productId() != null, "EXISTS (SELECT 1 FROM sale_lines x WHERE x.sale_id = s.id AND x.product_id = :productId)")
                .sql();
    }

    // One row per sale with its value before VAT (n) and cost (c), for sales in `statuses`.
    private static String saleTotalsCte(String statuses, String filters) {
        return """
                st AS (
                  SELECT s.id, s.sale_date, s.invoice_date, s.invoice_number, s.customer_id, s.warehouse_id, s.created_by,
                         s.payment_type, s.status, s.deposit_amount, s.price_approved_by, s.price_approved_at, s.price_approval_note,
                         SUM(%s) AS n, SUM(%s) AS c
                  FROM sales s
                  JOIN warehouses w ON w.id = s.warehouse_id
                  JOIN sale_lines sl ON sl.sale_id = s.id
                  JOIN products p ON p.id = sl.product_id
                  WHERE s.status IN (%s) AND %s
                  GROUP BY s.id
                ),
                t AS (
                  SELECT st.*, ROUND(n, 2) AS net, ROUND(n * 0.18, 2) AS vat, ROUND(n, 2) + ROUND(n * 0.18, 2) AS total,
                         ROUND(c, 2) AS cost, ROUND(n - c, 2) AS profit
                  FROM st
                )""".formatted(NET, COST, statuses, filters);
    }

    private static final String MARGIN = "CASE WHEN SUM(n) > 0 THEN ROUND(SUM(n - c) * 100 / SUM(n), 1) END";

    // Goods received into stock from purchase orders, one row per receipt line.
    private static String goodsReceivedCte(String filters) {
        return """
                gr AS (
                  SELECT a.id, a.created_at::date AS d, a.created_at, po.id AS po_id, po.supplier_id, po.payment_type, po.paid_method,
                         po.paid_account_id, a.warehouse_id, a.product_id, a.quantity AS qty, pol.unit_cost,
                         a.quantity * pol.unit_cost AS value
                  FROM stock_adjustments a
                  JOIN purchase_orders po ON po.id = CAST(substring(a.reason from 'PO #([0-9]+)') AS BIGINT)
                  JOIN products p ON p.id = a.product_id
                  JOIN LATERAL (SELECT unit_cost FROM purchase_order_lines l
                                WHERE l.purchase_order_id = po.id AND l.product_id = a.product_id ORDER BY l.id LIMIT 1) pol ON TRUE
                  WHERE a.adjustment_type = 'INCREASE' AND a.reason LIKE 'Received against PO #%%' AND %s
                )""".formatted(filters);
    }

    // ---------- running ----------

    @Transactional(readOnly = true)
    public ReportTableDto run(String key, ReportFilters given) {
        ReportDefinition def = Optional.ofNullable(ReportCatalog.BY_KEY.get(key))
                .orElseThrow(() -> new ResourceNotFoundException("No report called " + key));
        ReportFilters f = normalise(def, given);
        ReportTableDto now = runFor(def, f);
        // The same report for the period of equal length just before, for the cards' comparison.
        ReportTableDto before = null;
        LocalDate prevFrom = null, prevTo = null;
        if (f.from() != null) {
            LocalDate[] prev = previousPeriod(f.from(), f.to());
            prevFrom = prev[0];
            prevTo = prev[1];
            before = runFor(def, withPeriod(f, prevFrom, prevTo));
        }
        addDrillLinks(def, f, now.rows());
        return new ReportTableDto(now.key(), now.title(), now.from(), now.to(), now.columns(), now.rows(), now.totals(), now.chart(),
                now.notes(), highlights(key, now, before), prevFrom, prevTo);
    }

    // What a period is compared with, the way people compare: whole months with the months before,
    // this month so far with the same days last month, this year so far with the same dates last
    // year, anything else with the same number of days just before.
    static LocalDate[] previousPeriod(LocalDate from, LocalDate to) {
        boolean startsMonth = from.getDayOfMonth() == 1;
        boolean endsMonth = to.getDayOfMonth() == to.lengthOfMonth();
        if (startsMonth && from.getDayOfYear() == 1 && to.getYear() == from.getYear() && !(endsMonth && to.getMonthValue() == 12)) {
            return new LocalDate[]{from.minusYears(1), to.minusYears(1)};
        }
        if (startsMonth && endsMonth) {
            long months = ChronoUnit.MONTHS.between(java.time.YearMonth.from(from), java.time.YearMonth.from(to)) + 1;
            LocalDate prevFrom = from.minusMonths(months);
            return new LocalDate[]{prevFrom, prevFrom.plusMonths(months).minusDays(1)};
        }
        if (startsMonth && java.time.YearMonth.from(from).equals(java.time.YearMonth.from(to))) {
            LocalDate prevFrom = from.minusMonths(1);
            return new LocalDate[]{prevFrom, prevFrom.withDayOfMonth(Math.min(to.getDayOfMonth(), prevFrom.lengthOfMonth()))};
        }
        long days = ChronoUnit.DAYS.between(from, to) + 1;
        return new LocalDate[]{from.minusDays(days), from.minusDays(1)};
    }

    private static ReportFilters withPeriod(ReportFilters f, LocalDate from, LocalDate to) {
        return new ReportFilters(from, to, f.warehouseId(), f.branchId(), f.customerId(), f.sellerId(), f.productId(), f.categoryId(),
                f.supplierId(), f.method(), f.accountId(), f.paymentType(), f.movementType(), f.groupBy(), f.source(), f.year(),
                f.onlyLow(), f.status());
    }

    private static List<ReportHighlight> highlights(String key, ReportTableDto now, ReportTableDto before) {
        List<ReportHighlight> out = new ArrayList<>();
        for (ReportHighlights.Spec spec : ReportHighlights.BY_REPORT.getOrDefault(key, List.of())) {
            if ("_count".equals(spec.key())) {
                out.add(new ReportHighlight("_count", spec.countLabel(), "INT", BigDecimal.valueOf(now.rows().size()),
                        before == null ? null : BigDecimal.valueOf(before.rows().size()), spec.goodWhenUp()));
                continue;
            }
            ReportColumn col = now.columns().stream().filter(c -> c.key().equals(spec.key())).findFirst().orElse(null);
            if (col == null) continue;
            // Balances as of today are the same whatever the period: nothing to compare.
            boolean asOfToday = Set.of("owes_now", "owed_now").contains(col.key());
            out.add(new ReportHighlight(col.key(), col.label(), col.type(), decimal(now.totals().get(col.key())),
                    before == null || asOfToday ? null : decimal(before.totals().get(col.key())), spec.goodWhenUp()));
        }
        return out;
    }

    private static BigDecimal decimal(Object v) {
        return v instanceof BigDecimal b ? b : v instanceof Number n ? new BigDecimal(n.toString()) : null;
    }

    // ---------- drill-down: from a summary line to the detail behind it ----------

    // A link to another report with the filters it shares with this one, plus `set`.
    private static String link(String target, ReportFilters f, boolean keepPeriod, Map<String, Object> set) {
        ReportDefinition t = ReportCatalog.BY_KEY.get(target);
        Map<String, Object> q = new LinkedHashMap<>();
        if (keepPeriod && f.from() != null && t.filters().contains("period")) {
            q.put("preset", "CUSTOM");
            q.put("from", f.from());
            q.put("to", f.to());
        }
        Object[][] shared = {{"warehouse", "warehouseId", f.warehouseId()}, {"branch", "branchId", f.branchId()},
                {"seller", "sellerId", f.sellerId()}, {"customer", "customerId", f.customerId()},
                {"category", "categoryId", f.categoryId()}, {"supplier", "supplierId", f.supplierId()}};
        for (Object[] s : shared) if (s[2] != null && t.filters().contains((String) s[0])) q.put((String) s[1], s[2]);
        q.putAll(set);
        StringBuilder sb = new StringBuilder("/reports/r/").append(target);
        String sep = "?";
        for (Map.Entry<String, Object> e : q.entrySet()) {
            if (e.getValue() == null) continue;
            sb.append(sep).append(e.getKey()).append('=')
                    .append(java.net.URLEncoder.encode(String.valueOf(e.getValue()), java.nio.charset.StandardCharsets.UTF_8));
            sep = "&";
        }
        return sb.toString();
    }

    private static Map<String, Object> set(Object... kv) {
        Map<String, Object> m = new LinkedHashMap<>();
        for (int i = 0; i < kv.length; i += 2) m.put((String) kv[i], kv[i + 1]);
        return m;
    }

    // Periods reaching further back than a report allows start at its limit instead.
    private static Object since(Object date) {
        LocalDate limit = LocalDate.now().minusYears(3).plusDays(2);
        return date instanceof LocalDate d && d.isAfter(limit) ? d : limit;
    }

    private static void addDrillLinks(ReportDefinition def, ReportFilters f, List<Map<String, Object>> rows) {
        LocalDate today = LocalDate.now();
        for (Map<String, Object> r : rows) {
            // A day or period with nothing in it has nothing to open.
            if (isZero(r.get("sales")) && Set.of("sales-by-day", "sales-trend").contains(def.key())) continue;
            if (isZero(r.get("deliveries")) && "purchase-trend".equals(def.key())) continue;
            String to = switch (def.key()) {
                case "sales-by-day" -> link("sales-history", f, false, set("preset", "CUSTOM", "from", r.get("date"), "to", r.get("date")));
                case "items-sold" -> link("sales-history", f, true, set("productId", r.get("product_id")));
                case "sales-by-category" -> r.get("category_id") == null ? null : link("items-sold", f, true, set("categoryId", r.get("category_id")));
                case "sales-by-customer" -> link("sales-history", f, true, set("customerId", r.get("customer_id")));
                case "sales-by-seller" -> r.get("seller_id") == null ? null : link("sales-history", f, true, set("sellerId", r.get("seller_id")));
                case "sales-by-branch" -> link("sales-history", f, true, set("warehouseId", r.get("warehouse_id")));
                case "sales-trend" -> link("sales-history", f, false, set("preset", "CUSTOM", "from", r.get("bucket_start"), "to", r.get("bucket_end")));
                case "debtors" -> link("credit-sales", f, false, set("customerId", r.get("customer_id"), "status", "OPEN",
                        "preset", "CUSTOM", "from", since(r.get("oldest")), "to", today));
                case "creditors" -> link("purchases", f, false, set("supplierId", r.get("supplier_id"), "paymentType", "CREDIT",
                        "preset", "CUSTOM", "from", since(r.get("oldest")), "to", today));
                case "purchases-by-supplier" -> link("purchases", f, true, set("supplierId", r.get("supplier_id")));
                case "purchases-by-product" -> link("goods-received", f, true, set("productId", r.get("product_id")));
                case "stock-on-hand" -> link("stock-movements", f, false, set("productId", r.get("product_id"), "warehouseId", r.get("warehouse_id")));
                case "stock-summary" -> link("stock-movements", f, true, set("productId", r.get("product_id")));
                case "dead-stock", "turnover" -> link("stock-summary", f, true, set("productId", r.get("product_id")));
                case "purchase-trend" -> link("goods-received", f, false, set("preset", "CUSTOM", "from", r.get("bucket_start"), "to", r.get("bucket_end")));
                default -> null;
            };
            if (to != null) r.put("_link", to);
        }
    }

    private static boolean isZero(Object v) {
        return v instanceof Number n && n.doubleValue() == 0;
    }

    private ReportTableDto runFor(ReportDefinition def, ReportFilters f) {
        String key = def.key();
        Builder b = new Builder(def, f);
        switch (key) {
            case "sales-history" -> salesHistory(b);
            case "sales-by-day" -> salesByDay(b);
            case "items-sold" -> itemsSold(b);
            case "sales-by-category" -> salesByCategory(b);
            case "sales-by-customer" -> salesByCustomer(b);
            case "sales-by-seller" -> salesBySeller(b);
            case "sales-by-branch" -> salesByBranch(b);
            case "credit-sales" -> creditSales(b);
            case "quotations" -> quotations(b);
            case "sales-returns" -> salesReturns(b);
            case "cancelled-sales" -> cancelledSales(b);
            case "price-approvals" -> priceApprovals(b);
            case "stock-on-hand" -> stockOnHand(b);
            case "stock-summary" -> stockSummary(b);
            case "stock-movements" -> stockMovements(b);
            case "dead-stock" -> deadStock(b);
            case "turnover" -> turnover(b);
            case "purchases" -> purchases(b);
            case "goods-received" -> goodsReceived(b);
            case "purchases-by-supplier" -> purchasesBySupplier(b);
            case "purchases-by-product" -> purchasesByProduct(b);
            case "money-received" -> moneyReceived(b);
            case "money-paid" -> moneyPaid(b);
            case "cash-book" -> cashBook(b);
            case "debtors" -> debtors(b);
            case "creditors" -> creditors(b);
            case "customer-payments" -> customerPayments(b);
            case "supplier-payments" -> supplierPayments(b);
            case "sales-trend" -> salesTrend(b);
            case "sales-comparison" -> yearOnYear(b, true);
            case "purchase-trend" -> purchaseTrend(b);
            case "purchase-comparison" -> yearOnYear(b, false);
            case "sales-targets" -> salesTargets(b);
            default -> throw new ResourceNotFoundException("No report called " + key);
        }
        return b.build();
    }

    private static ReportFilters normalise(ReportDefinition def, ReportFilters f) {
        LocalDate from = f.from(), to = f.to();
        if (def.filters().contains("period")) {
            LocalDate today = LocalDate.now();
            if (to == null) to = today;
            if (from == null) from = switch (def.period()) {
                case "TODAY" -> today;
                case "THIS_YEAR" -> today.withDayOfYear(1);
                default -> today.withDayOfMonth(1);
            };
            if (from.isAfter(to)) throw new BusinessRuleException("The start date is after the end date");
            if (ChronoUnit.DAYS.between(from, to) > MAX_DAYS) throw new BusinessRuleException("Choose a period of at most 3 years");
        } else {
            from = null;
            to = null;
        }
        Integer year = f.year() != null ? f.year() : LocalDate.now().getYear();
        String groupBy = f.groupBy();
        if (groupBy == null || !Set.of("day", "week", "month").contains(groupBy)) {
            groupBy = from != null && ChronoUnit.DAYS.between(from, to) <= 62 ? "day" : "month";
        }
        return new ReportFilters(from, to, f.warehouseId(), f.branchId(), f.customerId(), f.sellerId(), f.productId(),
                f.categoryId(), f.supplierId(), blankToNull(f.method()), f.accountId(), blankToNull(f.paymentType()),
                blankToNull(f.movementType()), groupBy, blankToNull(f.source()), year, f.onlyLow(), blankToNull(f.status()));
    }

    private static String blankToNull(String s) {
        return s == null || s.isBlank() ? null : s.trim();
    }

    /** Collects one report's columns, rows, totals, chart and notes. */
    private final class Builder {
        final ReportDefinition def;
        final ReportFilters f;
        final MapSqlParameterSource p;
        List<ReportColumn> columns = List.of();
        List<Map<String, Object>> rows = List.of();
        Map<String, Object> totals = new LinkedHashMap<>();
        ReportChart chart;
        final List<String> notes = new ArrayList<>();
        // margin in the totals row = totals[profit] / totals[base]
        String marginKey, profitKey, baseKey;

        Builder(ReportDefinition def, ReportFilters f) {
            this.def = def;
            this.f = f;
            this.p = params(f);
        }

        void query(String sql, ReportColumn... cols) {
            columns = List.of(cols);
            List<Map<String, Object>> raw = jdbc.queryForList(sql + " LIMIT " + (MAX_ROWS + 1), p);
            if (raw.size() > MAX_ROWS) {
                raw = raw.subList(0, MAX_ROWS);
                notes.add("Only the first " + MAX_ROWS + " lines are shown — narrow the period or filters to see the rest.");
            }
            rows = raw.stream().map(ReportCatalogService::clean).toList();
        }

        void margin(String marginKey, String profitKey, String baseKey) {
            this.marginKey = marginKey;
            this.profitKey = profitKey;
            this.baseKey = baseKey;
        }

        void chart(String type, String x, Integer limit, String... seriesPairs) {
            List<ReportChart.Series> series = new ArrayList<>();
            for (int i = 0; i < seriesPairs.length; i += 2) series.add(new ReportChart.Series(seriesPairs[i], seriesPairs[i + 1]));
            chart = new ReportChart(type, x, series, limit);
        }

        ReportTableDto build() {
            for (ReportColumn c : columns) {
                if (!c.total()) continue;
                BigDecimal sum = BigDecimal.ZERO;
                for (Map<String, Object> r : rows) if (r.get(c.key()) instanceof Number n) sum = sum.add(new BigDecimal(n.toString()));
                totals.put(c.key(), sum);
            }
            if (marginKey != null && totals.get(profitKey) instanceof BigDecimal pr && totals.get(baseKey) instanceof BigDecimal base
                    && base.signum() != 0) {
                totals.put(marginKey, pr.multiply(BigDecimal.valueOf(100)).divide(base, 1, RoundingMode.HALF_UP));
            }
            return new ReportTableDto(def.key(), def.title(), f.from(), f.to(), columns, rows, totals, chart, notes, List.of(), null, null);
        }
    }

    // JDBC dates as plain dates/times, so they come out as "2026-11-28" and not as timestamps.
    private static Map<String, Object> clean(Map<String, Object> row) {
        Map<String, Object> out = new LinkedHashMap<>();
        row.forEach((k, v) -> {
            if (v instanceof java.sql.Date d) v = d.toLocalDate();
            else if (v instanceof java.sql.Timestamp ts) v = ts.toLocalDateTime().withNano(0);
            out.put(k, v);
        });
        return out;
    }

    // ---------- sales ----------

    private static final String PAYMENT_LABEL = "CASE WHEN t.payment_type = 'CASH' THEN 'Cash' WHEN t.deposit_amount > 0 THEN 'Partial' ELSE 'Credit' END";

    private void salesHistory(Builder b) {
        String cte = saleTotalsCte("'COMPLETED'", saleFilters(b.f, b.p, "s.sale_date", true));
        b.query("WITH " + cte + """
                 SELECT t.sale_date AS date, t.invoice_number AS invoice, cu.name AS customer, w.name AS warehouse,
                        u.full_name AS seller, %s AS payment, t.net, t.vat, t.total, t.cost, t.profit,
                        CASE WHEN t.n > 0 THEN ROUND((t.n - t.c) * 100 / t.n, 1) END AS margin, au.full_name AS approved_by,
                        '/sales/' || t.id AS _link
                 FROM t JOIN customers cu ON cu.id = t.customer_id JOIN warehouses w ON w.id = t.warehouse_id
                 LEFT JOIN users u ON u.id = t.created_by LEFT JOIN users au ON au.id = t.price_approved_by
                 ORDER BY t.sale_date, t.id""".formatted(PAYMENT_LABEL),
                date("date", "Date"), text("invoice", "Invoice"), text("customer", "Customer"), text("warehouse", "Branch / store"),
                text("seller", "Sold by"), text("payment", "Payment"), money("net", "Before VAT"), money("vat", "VAT"),
                money("total", "Total"), money("cost", "Cost"), money("profit", "Profit"), percent("margin", "Margin"),
                text("approved_by", "Price approved by"));
        b.margin("margin", "profit", "net");
    }

    private void salesByDay(Builder b) {
        String cte = saleTotalsCte("'COMPLETED'", saleFilters(b.f, b.p, "s.sale_date", true));
        b.query("WITH " + cte + """
                 , days AS (SELECT generate_series(CAST(:from AS DATE), CAST(:to AS DATE), INTERVAL '1 day')::date AS d)
                 SELECT days.d AS date, COUNT(t.id) AS sales,
                        COALESCE(SUM(t.total) FILTER (WHERE t.payment_type = 'CASH'), 0) AS cash_sales,
                        COALESCE(SUM(t.total) FILTER (WHERE t.payment_type <> 'CASH'), 0) AS credit_sales,
                        COALESCE(SUM(t.total), 0) AS total, COALESCE(SUM(t.net), 0) AS net, COALESCE(SUM(t.profit), 0) AS profit,
                        %s AS margin
                 FROM days LEFT JOIN t ON t.sale_date = days.d
                 GROUP BY days.d ORDER BY days.d""".formatted(MARGIN),
                date("date", "Day"), count("sales", "Sales"), money("cash_sales", "Cash sales"), money("credit_sales", "Credit & partial"),
                money("total", "Total"), money("net", "Before VAT"), money("profit", "Profit"), percent("margin", "Margin"));
        b.margin("margin", "profit", "net");
        b.chart("line", "date", null, "total", "Total sales", "profit", "Profit");
    }

    private void itemsSold(Builder b) {
        String where = saleFilters(b.f, b.p, "s.sale_date", true)
                + (b.f.categoryId() != null ? " AND p.category_id = :categoryId" : "");
        b.query("""
                SELECT RANK() OVER (ORDER BY SUM(%1$s) DESC) AS rank, p.id AS product_id, p.name AS product, p.sku, cat.name AS category, un.name AS unit,
                       SUM(sl.quantity) AS qty, ROUND(SUM(%1$s), 2) AS sales, ROUND(SUM(%2$s), 2) AS cost,
                       ROUND(SUM(%1$s) - SUM(%2$s), 2) AS profit,
                       CASE WHEN SUM(%1$s) > 0 THEN ROUND((SUM(%1$s) - SUM(%2$s)) * 100 / SUM(%1$s), 1) END AS margin,
                       ROUND(SUM(%1$s) * 100 / NULLIF(SUM(SUM(%1$s)) OVER (), 0), 1) AS share
                FROM sales s JOIN warehouses w ON w.id = s.warehouse_id JOIN sale_lines sl ON sl.sale_id = s.id
                JOIN products p ON p.id = sl.product_id LEFT JOIN categories cat ON cat.id = p.category_id
                LEFT JOIN units un ON un.id = p.unit_id
                WHERE s.status = 'COMPLETED' AND %3$s
                GROUP BY p.id, p.name, p.sku, cat.name, un.name
                ORDER BY sales DESC""".formatted(NET, COST, where),
                countNoTotal("rank", "#"), text("product", "Product"), text("sku", "SKU"), text("category", "Category"), text("unit", "Unit"),
                qty("qty", "Quantity sold"), money("sales", "Sales (before VAT)"), money("cost", "Cost"), money("profit", "Profit"),
                percent("margin", "Margin"), percent("share", "Share of sales"));
        b.margin("margin", "profit", "sales");
        b.chart("bar", "product", 10, "sales", "Sales (before VAT)", "profit", "Profit");
    }

    private void salesByCategory(Builder b) {
        String where = saleFilters(b.f, b.p, "s.sale_date", true);
        b.query("""
                SELECT COALESCE(cat.name, 'Uncategorised') AS category, MIN(cat.id) AS category_id, COUNT(DISTINCT p.id) AS products, COUNT(DISTINCT s.id) AS sales_count,
                       ROUND(SUM(%1$s), 2) AS sales, ROUND(SUM(%2$s), 2) AS cost, ROUND(SUM(%1$s) - SUM(%2$s), 2) AS profit,
                       CASE WHEN SUM(%1$s) > 0 THEN ROUND((SUM(%1$s) - SUM(%2$s)) * 100 / SUM(%1$s), 1) END AS margin,
                       ROUND(SUM(%1$s) * 100 / NULLIF(SUM(SUM(%1$s)) OVER (), 0), 1) AS share
                FROM sales s JOIN warehouses w ON w.id = s.warehouse_id JOIN sale_lines sl ON sl.sale_id = s.id
                JOIN products p ON p.id = sl.product_id LEFT JOIN categories cat ON cat.id = p.category_id
                WHERE s.status = 'COMPLETED' AND %3$s
                GROUP BY COALESCE(cat.name, 'Uncategorised')
                ORDER BY sales DESC""".formatted(NET, COST, where),
                text("category", "Category"), countNoTotal("products", "Products sold"), countNoTotal("sales_count", "Sales"),
                money("sales", "Sales (before VAT)"), money("cost", "Cost"), money("profit", "Profit"), percent("margin", "Margin"),
                percent("share", "Share of sales"));
        b.margin("margin", "profit", "sales");
        b.chart("bar", "category", 12, "sales", "Sales (before VAT)", "profit", "Profit");
    }

    private void salesByCustomer(Builder b) {
        String cte = saleTotalsCte("'COMPLETED'", saleFilters(b.f, b.p, "s.sale_date", true));
        b.query("WITH " + cte + """
                 SELECT cu.name AS customer, cu.phone, COUNT(t.id) AS sales, SUM(t.total) AS total, SUM(t.profit) AS profit, SUM(t.net) AS net,
                        %s AS margin, MAX(t.sale_date) AS last_sale, cu.current_balance AS owes_now, cu.id AS customer_id
                 FROM t JOIN customers cu ON cu.id = t.customer_id
                 GROUP BY cu.id ORDER BY total DESC""".formatted(MARGIN),
                text("customer", "Customer"), text("phone", "Phone"), count("sales", "Sales"), money("total", "Bought (incl. VAT)"),
                money("net", "Before VAT"), money("profit", "Profit"), percent("margin", "Margin"), date("last_sale", "Last sale"),
                money("owes_now", "Owes now"));
        b.margin("margin", "profit", "net");
        b.notes.add("“Owes now” is the customer's balance today, whatever the period.");
    }

    private void salesBySeller(Builder b) {
        String cte = saleTotalsCte("'COMPLETED'", saleFilters(b.f, b.p, "s.sale_date", true));
        b.query("WITH " + cte + """
                 SELECT COALESCE(u.full_name, 'Unknown') AS seller, t.created_by AS seller_id, COUNT(t.id) AS sales, SUM(t.total) AS total,
                        ROUND(SUM(t.total) / NULLIF(COUNT(t.id), 0), 2) AS average, SUM(t.net) AS net, SUM(t.profit) AS profit,
                        %s AS margin, COUNT(t.price_approved_at) AS below_margin,
                        COALESCE((SELECT SUM(sr.total_amount) FROM sales_returns sr WHERE sr.sale_id IN
                                  (SELECT x.id FROM t x WHERE x.created_by IS NOT DISTINCT FROM t.created_by)), 0) AS returned
                 FROM t LEFT JOIN users u ON u.id = t.created_by
                 GROUP BY t.created_by, u.full_name ORDER BY total DESC""".formatted(MARGIN),
                text("seller", "Salesperson"), count("sales", "Sales"), money("total", "Sold (incl. VAT)"), moneyNoTotal("average", "Average sale"),
                money("net", "Before VAT"), money("profit", "Profit"), percent("margin", "Margin"),
                count("below_margin", "Below-margin sales"), money("returned", "Returned later"));
        b.margin("margin", "profit", "net");
        b.chart("bar", "seller", 12, "total", "Sold (incl. VAT)", "profit", "Profit");
    }

    private void salesByBranch(Builder b) {
        String cte = saleTotalsCte("'COMPLETED'", saleFilters(b.f, b.p, "s.sale_date", true));
        b.query("WITH " + cte + """
                 SELECT COALESCE(br.name, '—') AS branch, w.name AS warehouse, w.id AS warehouse_id, COUNT(t.id) AS sales, SUM(t.total) AS total,
                        SUM(t.net) AS net, SUM(t.profit) AS profit, %s AS margin,
                        ROUND(SUM(t.total) * 100 / NULLIF(SUM(SUM(t.total)) OVER (), 0), 1) AS share
                 FROM t JOIN warehouses w ON w.id = t.warehouse_id LEFT JOIN branches br ON br.id = w.branch_id
                 GROUP BY br.name, w.id, w.name ORDER BY total DESC""".formatted(MARGIN),
                text("branch", "Branch"), text("warehouse", "Store"), count("sales", "Sales"), money("total", "Sold (incl. VAT)"),
                money("net", "Before VAT"), money("profit", "Profit"), percent("margin", "Margin"), percent("share", "Share"));
        b.margin("margin", "profit", "net");
        b.chart("bar", "warehouse", null, "total", "Sold (incl. VAT)", "profit", "Profit");
    }

    // What is still owed on each credit sale: total − payments − returns credited to the account.
    private static final String SALE_BALANCE = """
            , paid AS (SELECT sale_id, SUM(amount) AS amount FROM sale_payments GROUP BY sale_id),
              credited AS (SELECT sale_id, SUM(credited_amount) AS amount FROM sales_returns GROUP BY sale_id),
              bal AS (
                SELECT t.*, COALESCE(paid.amount, 0) AS paid, COALESCE(credited.amount, 0) AS credited,
                       t.total - COALESCE(paid.amount, 0) - COALESCE(credited.amount, 0) AS balance,
                       CURRENT_DATE - COALESCE(t.invoice_date, t.sale_date) AS age
                FROM t LEFT JOIN paid ON paid.sale_id = t.id LEFT JOIN credited ON credited.sale_id = t.id
              )""";

    private void creditSales(Builder b) {
        String filters = saleFilters(b.f, b.p, "s.sale_date", true) + " AND s.payment_type = 'CREDIT'";
        String status = "OPEN".equals(b.f.status()) ? "WHERE bal.balance > 0.005" : "PAID".equals(b.f.status()) ? "WHERE bal.balance <= 0.005" : "";
        b.query("WITH " + saleTotalsCte("'COMPLETED'", filters) + SALE_BALANCE + """
                 SELECT bal.sale_date AS date, bal.invoice_number AS invoice, cu.name AS customer, u.full_name AS seller,
                        bal.total, bal.paid, bal.credited, GREATEST(bal.balance, 0) AS balance,
                        CASE WHEN bal.balance > 0.005 THEN bal.age END AS days_open, '/sales/' || bal.id AS _link
                 FROM bal JOIN customers cu ON cu.id = bal.customer_id LEFT JOIN users u ON u.id = bal.created_by
                 %s ORDER BY bal.sale_date, bal.id""".formatted(status),
                date("date", "Date"), text("invoice", "Invoice"), text("customer", "Customer"), text("seller", "Sold by"),
                money("total", "Total"), money("paid", "Paid"), money("credited", "Returns credited"), money("balance", "Still owed"),
                countNoTotal("days_open", "Days unpaid"));
    }

    private void quotations(Builder b) {
        String cte = saleTotalsCte("'QUOTATION','CONFIRMED'", saleFilters(b.f, b.p, "s.sale_date", true));
        b.query("WITH " + cte + """
                 SELECT t.sale_date AS date, 'Q-' || LPAD(t.id::text, 6, '0') AS number, cu.name AS customer,
                        CASE t.status WHEN 'QUOTATION' THEN 'Quotation' ELSE 'Confirmed order' END AS status,
                        u.full_name AS seller, t.total, t.profit, CURRENT_DATE - t.sale_date AS age, '/sales/' || t.id AS _link
                 FROM t JOIN customers cu ON cu.id = t.customer_id LEFT JOIN users u ON u.id = t.created_by
                 ORDER BY t.sale_date, t.id""",
                date("date", "Date"), text("number", "Number"), text("customer", "Customer"), text("status", "Status"),
                text("seller", "Prepared by"), money("total", "Total"), money("profit", "Expected profit"), countNoTotal("age", "Days open"));
    }

    private void salesReturns(Builder b) {
        String where = new Where(b.p)
                .add(true, "sr.return_date >= :from AND sr.return_date <= :to")
                .add(b.f.customerId() != null, "s.customer_id = :customerId").sql();
        b.query("""
                SELECT sr.return_date AS date, sr.return_number AS number, s.invoice_number AS invoice, cu.name AS customer,
                       sr.total_amount AS total, sr.credited_amount AS credited, sr.refunded_amount AS refunded,
                       %s AS refund, CASE WHEN sr.is_reversal THEN 'Whole sale reversed' ELSE 'Part returned' END AS kind,
                       sr.reason, u.full_name AS by_user, '/sales/' || s.id AS _link
                FROM sales_returns sr JOIN sales s ON s.id = sr.sale_id JOIN customers cu ON cu.id = s.customer_id
                LEFT JOIN users u ON u.id = sr.created_by
                WHERE %s ORDER BY sr.return_date, sr.id""".formatted(methodLabel("sr.refund_method"), where),
                date("date", "Date"), text("number", "Credit note"), text("invoice", "Invoice"), text("customer", "Customer"),
                money("total", "Value"), money("credited", "Credited to account"), money("refunded", "Refunded"), text("refund", "How"),
                text("kind", "Kind"), text("reason", "Reason"), text("by_user", "Recorded by"));
    }

    private void cancelledSales(Builder b) {
        String cte = saleTotalsCte("'CANCELLED','REVERSED'", saleFilters(b.f, b.p, "s.sale_date", true));
        b.query("WITH " + cte + """
                 SELECT t.sale_date AS date, COALESCE(t.invoice_number, 'Q-' || LPAD(t.id::text, 6, '0')) AS number, cu.name AS customer,
                        CASE t.status WHEN 'CANCELLED' THEN 'Cancelled before completion' ELSE 'Reversed after completion' END AS status,
                        t.total, u.full_name AS seller, ru.full_name AS reversed_by, rv.reason, '/sales/' || t.id AS _link
                 FROM t JOIN customers cu ON cu.id = t.customer_id LEFT JOIN users u ON u.id = t.created_by
                 LEFT JOIN sales_returns rv ON rv.sale_id = t.id AND rv.is_reversal
                 LEFT JOIN users ru ON ru.id = rv.created_by
                 ORDER BY t.sale_date, t.id""",
                date("date", "Date"), text("number", "Number"), text("customer", "Customer"), text("status", "What happened"),
                money("total", "Value"), text("seller", "Prepared by"), text("reversed_by", "Reversed by"), text("reason", "Reason"));
        b.notes.add("Who cancelled a quotation is in the Audit log.");
    }

    private void priceApprovals(Builder b) {
        String cte = saleTotalsCte("'COMPLETED'", saleFilters(b.f, b.p, "s.sale_date", true) + " AND s.price_approved_at IS NOT NULL");
        b.query("WITH " + cte + """
                 SELECT t.sale_date AS date, t.invoice_number AS invoice, cu.name AS customer, u.full_name AS seller,
                        au.full_name AS approved_by, t.price_approval_note AS note, t.total, t.net, t.profit,
                        CASE WHEN t.n > 0 THEN ROUND((t.n - t.c) * 100 / t.n, 1) END AS margin, '/sales/' || t.id AS _link
                 FROM t JOIN customers cu ON cu.id = t.customer_id LEFT JOIN users u ON u.id = t.created_by
                 LEFT JOIN users au ON au.id = t.price_approved_by
                 ORDER BY t.sale_date, t.id""",
                date("date", "Date"), text("invoice", "Invoice"), text("customer", "Customer"), text("seller", "Sold by"),
                text("approved_by", "Approved by"), text("note", "Reason given"), money("total", "Total"), money("net", "Before VAT"),
                money("profit", "Profit"), percent("margin", "Margin"));
        b.margin("margin", "profit", "net");
    }

    // ---------- stock & purchases ----------

    private void stockOnHand(Builder b) {
        String where = new Where(b.p)
                .add(true, "p.is_active")
                .add(b.f.warehouseId() != null, "si.warehouse_id = :warehouseId")
                .add(b.f.branchId() != null, "w.branch_id = :branchId")
                .add(b.f.categoryId() != null, "p.category_id = :categoryId")
                .add(Boolean.TRUE.equals(b.f.onlyLow()), "si.quantity <= p.reorder_level")
                .add(!Boolean.TRUE.equals(b.f.onlyLow()), "(si.quantity <> 0 OR si.quantity <= p.reorder_level AND p.reorder_level > 0)")
                .sql();
        b.query("""
                SELECT p.name AS product, p.id AS product_id, w.id AS warehouse_id, p.sku, cat.name AS category, w.name AS warehouse,
                       si.quantity AS qty, un.name AS unit,
                       p.reorder_level AS reorder_level, p.cost_price AS unit_cost, ROUND(si.quantity * p.cost_price, 2) AS value,
                       ROUND(si.quantity * p.selling_price, 2) AS sell_value,
                       CASE WHEN si.quantity <= 0 THEN 'Out of stock' WHEN si.quantity <= p.reorder_level THEN 'Low' ELSE 'OK' END AS status
                FROM stock_items si JOIN products p ON p.id = si.product_id JOIN warehouses w ON w.id = si.warehouse_id
                LEFT JOIN categories cat ON cat.id = p.category_id LEFT JOIN units un ON un.id = p.unit_id
                WHERE %s ORDER BY p.name, w.name""".formatted(where),
                text("product", "Product"), text("sku", "SKU"), text("category", "Category"), text("warehouse", "Store"),
                qtyNoTotal("qty", "In stock"), text("unit", "Unit"), qtyNoTotal("reorder_level", "Reorder at"),
                moneyNoTotal("unit_cost", "Unit cost"), money("value", "Value at cost"), money("sell_value", "Value at selling price"),
                text("status", "Status"));
        b.notes.add("As of right now, at today's cost prices. The Inventory account in the books can differ by a little rounding "
                + "from average costs (Accounting Health flags it if it grows).");
    }

    // Opening and closing stock for the period come from today's stock less the movements since.
    private String stockSummarySql(Builder b) {
        String whA = b.f.warehouseId() != null ? "a.warehouse_id = :warehouseId" : "TRUE";
        String whS = b.f.warehouseId() != null ? "si.warehouse_id = :warehouseId" : "TRUE";
        String where = new Where(b.p)
                .add(b.f.categoryId() != null, "p.category_id = :categoryId")
                .add(b.f.productId() != null, "p.id = :productId").sql();
        return """
                WITH cur AS (SELECT si.product_id, SUM(si.quantity) AS q FROM stock_items si WHERE %1$s GROUP BY si.product_id),
                mv AS (
                  SELECT a.product_id,
                         SUM(CASE WHEN a.created_at::date > :to THEN %2$s ELSE 0 END) AS after_period,
                         SUM(CASE WHEN a.created_at::date BETWEEN :from AND :to THEN %2$s ELSE 0 END) AS in_period,
                         SUM(CASE WHEN a.created_at::date BETWEEN :from AND :to AND a.adjustment_type = 'INCREASE' THEN a.quantity ELSE 0 END) AS received,
                         SUM(CASE WHEN a.created_at::date BETWEEN :from AND :to AND a.adjustment_type = 'DECREASE' THEN a.quantity ELSE 0 END) AS sold,
                         SUM(CASE WHEN a.created_at::date BETWEEN :from AND :to AND a.adjustment_type = 'RETURN_IN' THEN a.quantity ELSE 0 END) AS returned_in,
                         SUM(CASE WHEN a.created_at::date BETWEEN :from AND :to AND a.adjustment_type = 'RETURN_OUT' THEN a.quantity ELSE 0 END) AS returned_out,
                         SUM(CASE WHEN a.created_at::date BETWEEN :from AND :to AND a.adjustment_type = 'DAMAGE' THEN a.quantity ELSE 0 END) AS damaged,
                         SUM(CASE WHEN a.created_at::date BETWEEN :from AND :to AND a.adjustment_type = 'TRANSFER_IN' THEN a.quantity
                                  WHEN a.created_at::date BETWEEN :from AND :to AND a.adjustment_type = 'TRANSFER_OUT' THEN -a.quantity ELSE 0 END) AS transfers,
                         SUM(CASE WHEN a.created_at::date BETWEEN :from AND :to AND a.adjustment_type = 'RECOUNT' THEN a.quantity ELSE 0 END) AS counted
                  FROM stock_adjustments a WHERE %3$s GROUP BY a.product_id
                ),
                summary AS (
                  SELECT p.id, p.name AS product, p.sku, cat.name AS category, un.name AS unit, p.cost_price,
                         COALESCE(cur.q, 0) - COALESCE(mv.after_period, 0) - COALESCE(mv.in_period, 0) AS opening,
                         COALESCE(mv.received, 0) AS received, COALESCE(mv.sold, 0) AS sold,
                         COALESCE(mv.returned_in, 0) AS returned_in, COALESCE(mv.returned_out, 0) AS returned_out,
                         COALESCE(mv.damaged, 0) AS damaged, COALESCE(mv.transfers, 0) AS transfers, COALESCE(mv.counted, 0) AS counted,
                         COALESCE(cur.q, 0) - COALESCE(mv.after_period, 0) AS closing
                  FROM products p LEFT JOIN cur ON cur.product_id = p.id LEFT JOIN mv ON mv.product_id = p.id
                  LEFT JOIN categories cat ON cat.id = p.category_id LEFT JOIN units un ON un.id = p.unit_id
                  WHERE (cur.product_id IS NOT NULL OR mv.product_id IS NOT NULL) AND %4$s
                )""".formatted(whS, SIGNED, whA, where);
    }

    private void stockSummary(Builder b) {
        b.query(stockSummarySql(b) + """
                 SELECT id AS product_id, product, sku, category, unit, opening, received, sold, returned_in, returned_out, damaged, transfers, counted, closing,
                        ROUND(closing * cost_price, 2) AS closing_value
                 FROM summary
                 WHERE opening <> 0 OR closing <> 0 OR received <> 0 OR sold <> 0 OR damaged <> 0 OR transfers <> 0 OR counted <> 0
                 ORDER BY product""",
                text("product", "Product"), text("sku", "SKU"), text("category", "Category"), text("unit", "Unit"),
                qty("opening", "Opening"), qty("received", "Received"), qty("sold", "Sold"), qty("returned_in", "Returned by customers"),
                qty("returned_out", "Returned to suppliers"), qty("damaged", "Damaged / lost"), qty("transfers", "Transfers in − out"),
                qty("counted", "Count corrections"), qty("closing", "Closing"), money("closing_value", "Closing value"));
        b.notes.add("Opening + received − sold + returned by customers − returned to suppliers − damaged + transfers + count corrections = closing.");
        if (b.f.warehouseId() == null) b.notes.add("All stores together, so transfers between them cancel out.");
    }

    private static final String MOVEMENT_LABEL = """
            CASE a.adjustment_type WHEN 'INCREASE' THEN CASE WHEN a.reason LIKE 'Received against PO%' THEN 'Received from supplier'
                                                             WHEN a.reason = 'Opening stock' THEN 'Opening stock' ELSE 'Added' END
              WHEN 'DECREASE' THEN CASE WHEN a.reason LIKE 'Sold on Sale%' THEN 'Sold' ELSE 'Removed' END
              WHEN 'DAMAGE' THEN 'Damaged / lost' WHEN 'TRANSFER_IN' THEN 'Transfer in' WHEN 'TRANSFER_OUT' THEN 'Transfer out'
              WHEN 'RETURN_IN' THEN 'Returned by customer' WHEN 'RETURN_OUT' THEN 'Returned to supplier' WHEN 'RECOUNT' THEN 'Stock count'
              ELSE a.adjustment_type END""";

    private void stockMovements(Builder b) {
        String where = new Where(b.p)
                .add(true, "a.created_at::date BETWEEN :from AND :to")
                .add(b.f.warehouseId() != null, "a.warehouse_id = :warehouseId")
                .add(b.f.productId() != null, "a.product_id = :productId")
                .add(b.f.movementType() != null, "a.adjustment_type = :movementType").sql();
        b.query("""
                SELECT a.created_at AS time, p.name AS product, w.name AS warehouse, %s AS movement,
                       CASE WHEN %2$s > 0 THEN %2$s END AS qty_in, CASE WHEN %2$s < 0 THEN -%2$s END AS qty_out,
                       a.reason, u.full_name AS by_user
                FROM stock_adjustments a JOIN products p ON p.id = a.product_id JOIN warehouses w ON w.id = a.warehouse_id
                LEFT JOIN users u ON u.id = a.performed_by
                WHERE %3$s ORDER BY a.created_at, a.id""".formatted(MOVEMENT_LABEL, SIGNED, where),
                date("time", "When"), text("product", "Product"), text("warehouse", "Store"), text("movement", "Movement"),
                qty("qty_in", "In"), qty("qty_out", "Out"), text("reason", "Details"), text("by_user", "By"));
    }

    private void deadStock(Builder b) {
        String where = new Where(b.p)
                .add(b.f.warehouseId() != null, "si.warehouse_id = :warehouseId")
                .add(b.f.categoryId() != null, "p.category_id = :categoryId").sql();
        String saleWh = b.f.warehouseId() != null ? " AND s.warehouse_id = :warehouseId" : "";
        b.query("""
                WITH stock AS (
                  SELECT p.id, p.name, p.sku, cat.name AS category, p.cost_price, SUM(si.quantity) AS qty
                  FROM stock_items si JOIN products p ON p.id = si.product_id LEFT JOIN categories cat ON cat.id = p.category_id
                  WHERE p.is_active AND %s GROUP BY p.id, p.name, p.sku, cat.name, p.cost_price HAVING SUM(si.quantity) > 0
                ),
                sold AS (
                  SELECT sl.product_id, MAX(s.sale_date) AS last_sold,
                         SUM(sl.quantity) FILTER (WHERE s.sale_date BETWEEN :from AND :to) AS sold_in_period
                  FROM sales s JOIN sale_lines sl ON sl.sale_id = s.id
                  WHERE s.status = 'COMPLETED' AND s.sale_date <= :to%s GROUP BY sl.product_id
                )
                SELECT stock.id AS product_id, stock.name AS product, stock.sku, stock.category, stock.qty, ROUND(stock.qty * stock.cost_price, 2) AS value,
                       sold.last_sold, CAST(:to AS DATE) - sold.last_sold AS days_since, COALESCE(sold.sold_in_period, 0) AS sold_in_period,
                       CASE WHEN sold.last_sold IS NULL THEN 'Never sold' WHEN COALESCE(sold.sold_in_period, 0) = 0 THEN 'Not sold in period'
                            WHEN CAST(:to AS DATE) - sold.last_sold > 60 THEN 'Slow' ELSE 'Selling' END AS status
                FROM stock LEFT JOIN sold ON sold.product_id = stock.id
                ORDER BY sold.last_sold NULLS FIRST, value DESC""".formatted(where, saleWh),
                text("product", "Product"), text("sku", "SKU"), text("category", "Category"), qtyNoTotal("qty", "In stock"),
                money("value", "Value at cost"), date("last_sold", "Last sold"), countNoTotal("days_since", "Days since"),
                qtyNoTotal("sold_in_period", "Sold in period"), text("status", "Status"));
        b.notes.add("Money tied up in stock that isn't selling is at the top.");
    }

    private void turnover(Builder b) {
        long days = ChronoUnit.DAYS.between(b.f.from(), b.f.to()) + 1;
        b.p.addValue("days", days);
        b.query(stockSummarySql(b) + """
                 SELECT id AS product_id, product, sku, category, sold, opening, closing, ROUND((opening + closing) / 2, 2) AS average_stock,
                        CASE WHEN (opening + closing) > 0 AND sold > 0 THEN ROUND(sold / ((opening + closing) / 2), 2) END AS turnover,
                        CASE WHEN sold > 0 THEN ROUND(closing / (sold / :days), 0) END AS days_of_stock
                 FROM summary WHERE sold > 0 OR closing > 0
                 ORDER BY turnover DESC NULLS LAST""",
                text("product", "Product"), text("sku", "SKU"), text("category", "Category"), qtyNoTotal("sold", "Sold"),
                qtyNoTotal("opening", "Opening"), qtyNoTotal("closing", "Closing"), qtyNoTotal("average_stock", "Average stock"),
                qtyNoTotal("turnover", "Turnover (times)"), countNoTotal("days_of_stock", "Days of stock left"));
        b.notes.add("Turnover = quantity sold ÷ average stock. Days of stock left = closing stock at the period's selling rate.");
    }

    private void purchases(Builder b) {
        String where = new Where(b.p)
                .add(true, "po.order_date BETWEEN :from AND :to")
                .add(b.f.warehouseId() != null, "po.warehouse_id = :warehouseId")
                .add(b.f.supplierId() != null, "po.supplier_id = :supplierId")
                .add(b.f.paymentType() != null, "po.payment_type = :paymentType").sql();
        b.query("""
                WITH lines AS (
                  SELECT purchase_order_id, SUM(quantity_ordered * unit_cost) AS ordered, SUM(quantity_received * unit_cost) AS received
                  FROM purchase_order_lines GROUP BY purchase_order_id
                ),
                po_t AS (
                  SELECT po.*, ROUND(l.ordered, 2) + ROUND(l.ordered * 0.18, 2) AS ordered_total,
                         ROUND(l.received, 2) + ROUND(l.received * 0.18, 2) AS received_total,
                         COALESCE((SELECT SUM(amount) FROM supplier_payments sp WHERE sp.purchase_order_id = po.id), 0) AS paid_later,
                         COALESCE((SELECT SUM(total_amount) FROM purchase_returns pr WHERE pr.purchase_order_id = po.id), 0) AS returned,
                         COALESCE((SELECT SUM(total_amount) FROM purchase_returns pr WHERE pr.purchase_order_id = po.id
                                   AND pr.refund_method = 'ACCOUNT_CREDIT'), 0) AS credited
                  FROM purchase_orders po JOIN lines l ON l.purchase_order_id = po.id WHERE %s
                )
                SELECT po_t.order_date AS date, 'PO #' || po_t.id AS po, su.name AS supplier, w.name AS warehouse,
                       INITCAP(REPLACE(po_t.status, '_', ' ')) AS status, CASE po_t.payment_type WHEN 'CASH' THEN 'Cash' ELSE 'Credit' END AS payment,
                       po_t.ordered_total AS ordered, po_t.received_total AS received,
                       CASE WHEN po_t.payment_type = 'CASH' THEN po_t.received_total ELSE po_t.paid_later END AS paid,
                       po_t.returned,
                       CASE WHEN po_t.payment_type = 'CASH' THEN 0
                            ELSE GREATEST(po_t.received_total - po_t.paid_later - po_t.credited, 0) END AS owed,
                       '/purchase-orders/' || po_t.id AS _link
                FROM po_t JOIN suppliers su ON su.id = po_t.supplier_id JOIN warehouses w ON w.id = po_t.warehouse_id
                ORDER BY po_t.order_date, po_t.id""".formatted(where),
                date("date", "Ordered"), text("po", "Order"), text("supplier", "Supplier"), text("warehouse", "Store"),
                text("status", "Status"), text("payment", "Payment"), money("ordered", "Ordered (incl. VAT)"),
                money("received", "Received (incl. VAT)"), money("paid", "Paid"), money("returned", "Returned"), money("owed", "Still owed"));
    }

    private String grFilters(Builder b, boolean period) {
        return new Where(b.p)
                .add(period, "a.created_at::date BETWEEN :from AND :to")
                .add(b.f.warehouseId() != null, "a.warehouse_id = :warehouseId")
                .add(b.f.supplierId() != null, "po.supplier_id = :supplierId")
                .add(b.f.productId() != null, "a.product_id = :productId")
                .add(b.f.categoryId() != null, "p.category_id = :categoryId").sql();
    }

    private void goodsReceived(Builder b) {
        b.query("WITH " + goodsReceivedCte(grFilters(b, true)) + """
                 SELECT gr.d AS date, 'PO #' || gr.po_id AS po, su.name AS supplier, w.name AS warehouse, p.name AS product,
                        gr.qty, un.name AS unit, gr.unit_cost, ROUND(gr.value, 2) AS value, '/purchase-orders/' || gr.po_id AS _link
                 FROM gr JOIN suppliers su ON su.id = gr.supplier_id JOIN warehouses w ON w.id = gr.warehouse_id
                 JOIN products p ON p.id = gr.product_id LEFT JOIN units un ON un.id = p.unit_id
                 ORDER BY gr.created_at, gr.id""",
                date("date", "Received"), text("po", "Order"), text("supplier", "Supplier"), text("warehouse", "Store"),
                text("product", "Product"), qtyNoTotal("qty", "Quantity"), text("unit", "Unit"), moneyNoTotal("unit_cost", "Unit cost"),
                money("value", "Value (excl. VAT)"));
    }

    private void purchasesBySupplier(Builder b) {
        b.query("WITH " + goodsReceivedCte(grFilters(b, true)) + ", " + CREDITOR_CTE + """
                 , per AS (SELECT supplier_id, COUNT(DISTINCT po_id) AS orders, SUM(value) AS value, MAX(d) AS last_delivery
                           FROM gr GROUP BY supplier_id)
                 SELECT su.name AS supplier, su.id AS supplier_id, su.phone, per.orders, ROUND(per.value, 2) + ROUND(per.value * 0.18, 2) AS received,
                        COALESCE((SELECT SUM(amount) FROM supplier_payments sp WHERE sp.supplier_id = su.id
                                  AND sp.payment_date BETWEEN :from AND :to), 0) AS paid,
                        COALESCE((SELECT SUM(pr.total_amount) FROM purchase_returns pr JOIN purchase_orders o ON o.id = pr.purchase_order_id
                                  WHERE o.supplier_id = su.id AND pr.return_date BETWEEN :from AND :to), 0) AS returned,
                        COALESCE((SELECT SUM(owed) FROM owing ow WHERE ow.supplier_id = su.id), 0) AS owed_now, per.last_delivery
                 FROM per JOIN suppliers su ON su.id = per.supplier_id
                 ORDER BY received DESC""",
                text("supplier", "Supplier"), text("phone", "Phone"), count("orders", "Orders delivered"),
                money("received", "Received (incl. VAT)"), money("paid", "Paid in period"), money("returned", "Returned"),
                money("owed_now", "Owed now"), date("last_delivery", "Last delivery"));
        b.chart("bar", "supplier", 10, "received", "Received (incl. VAT)");
    }

    private void purchasesByProduct(Builder b) {
        b.query("WITH " + goodsReceivedCte(grFilters(b, true)) + """
                 SELECT p.name AS product, p.id AS product_id, p.sku, cat.name AS category, SUM(gr.qty) AS qty, un.name AS unit, ROUND(SUM(gr.value), 2) AS value,
                        ROUND(SUM(gr.value) / NULLIF(SUM(gr.qty), 0), 2) AS average_cost,
                        (ARRAY_AGG(gr.unit_cost ORDER BY gr.created_at DESC))[1] AS last_cost, COUNT(DISTINCT gr.supplier_id) AS suppliers
                 FROM gr JOIN products p ON p.id = gr.product_id LEFT JOIN categories cat ON cat.id = p.category_id
                 LEFT JOIN units un ON un.id = p.unit_id
                 GROUP BY p.id, p.name, p.sku, cat.name, un.name ORDER BY value DESC""",
                text("product", "Product"), text("sku", "SKU"), text("category", "Category"), qtyNoTotal("qty", "Quantity"),
                text("unit", "Unit"), money("value", "Value (excl. VAT)"), moneyNoTotal("average_cost", "Average cost"),
                moneyNoTotal("last_cost", "Last cost"), countNoTotal("suppliers", "Suppliers"));
    }

    // What is still owed on each credit purchase order: received (incl. VAT) − paid − returns credited.
    private static final String CREDITOR_CTE = """
            owing AS (
              SELECT po.id, po.supplier_id, po.order_date,
                     ROUND(SUM(l.quantity_received * l.unit_cost), 2) + ROUND(SUM(l.quantity_received * l.unit_cost) * 0.18, 2)
                       - COALESCE((SELECT SUM(amount) FROM supplier_payments sp WHERE sp.purchase_order_id = po.id), 0)
                       - COALESCE((SELECT SUM(total_amount) FROM purchase_returns pr WHERE pr.purchase_order_id = po.id
                                   AND pr.refund_method = 'ACCOUNT_CREDIT'), 0) AS owed
              FROM purchase_orders po JOIN purchase_order_lines l ON l.purchase_order_id = po.id
              WHERE po.payment_type = 'CREDIT'
              GROUP BY po.id
            )""";

    // ---------- money ----------

    // Every payment in, one row each: cash sales (per way paid), payments on account, supplier refunds.
    private static final String MONEY_IN = """
            cash_sales AS (
              SELECT s.id, COALESCE(s.invoice_date, s.sale_date) AS d, s.invoice_number, s.customer_id, s.deposit_method, s.deposit_account_id,
                     ROUND(SUM(%1$s), 2) + ROUND(SUM(%1$s) * 0.18, 2) AS total
              FROM sales s JOIN sale_lines sl ON sl.sale_id = s.id
              WHERE s.status IN ('COMPLETED', 'REVERSED') AND s.payment_type = 'CASH'
                AND COALESCE(s.invoice_date, s.sale_date) BETWEEN :from AND :to
              GROUP BY s.id
            ),
            money_in AS (
              SELECT cs.d, 'CASH_SALE' AS source, 'Cash sale' AS source_label, cs.invoice_number AS reference, cu.name AS party,
                     cs.customer_id, NULL::bigint AS supplier_id, spw.method, spw.account_id, spw.amount, '/sales/' || cs.id AS link
              FROM cash_sales cs JOIN sale_paid_with spw ON spw.sale_id = cs.id JOIN customers cu ON cu.id = cs.customer_id
              UNION ALL
              SELECT cs.d, 'CASH_SALE', 'Cash sale', cs.invoice_number, cu.name, cs.customer_id, NULL, COALESCE(cs.deposit_method, 'CASH'),
                     cs.deposit_account_id, cs.total, '/sales/' || cs.id
              FROM cash_sales cs JOIN customers cu ON cu.id = cs.customer_id
              WHERE NOT EXISTS (SELECT 1 FROM sale_paid_with x WHERE x.sale_id = cs.id)
              UNION ALL
              SELECT sp.payment_date, 'ON_ACCOUNT', CASE WHEN sp.notes LIKE 'Partial payment with%%' THEN 'Part payment with sale'
                                                         ELSE 'Payment on account' END,
                     s.invoice_number, cu.name, s.customer_id, NULL, sp.payment_method, sp.account_id, sp.amount, '/sales/' || s.id
              FROM sale_payments sp JOIN sales s ON s.id = sp.sale_id JOIN customers cu ON cu.id = s.customer_id
              WHERE sp.payment_date BETWEEN :from AND :to
              UNION ALL
              SELECT pr.return_date, 'SUPPLIER_REFUND', 'Supplier refund', pr.return_number, su.name, NULL, po.supplier_id, pr.refund_method,
                     NULL, pr.total_amount, '/purchase-orders/' || po.id
              FROM purchase_returns pr JOIN purchase_orders po ON po.id = pr.purchase_order_id JOIN suppliers su ON su.id = po.supplier_id
              WHERE pr.refund_method <> 'ACCOUNT_CREDIT' AND pr.return_date BETWEEN :from AND :to
            )""".formatted(NET);

    // Every payment out: expenses, supplier payments, cash purchases (when received), customer refunds.
    private String moneyOut() {
        return goodsReceivedCte("a.created_at::date BETWEEN :from AND :to") + """
                , money_out AS (
                  SELECT e.expense_date AS d, 'EXPENSE' AS source, 'Expense — ' || cat.name AS source_label, e.expense_number AS reference,
                         COALESCE(e.payee, e.description) AS party, NULL::bigint AS customer_id, NULL::bigint AS supplier_id,
                         e.paid_method AS method, e.paid_account_id AS account_id, e.amount, '/expenses' AS link
                  FROM expenses e JOIN accounts cat ON cat.id = e.category_account_id
                  WHERE e.status = 'RECORDED' AND e.expense_date BETWEEN :from AND :to
                  UNION ALL
                  SELECT sp.payment_date, 'SUPPLIER_PAYMENT', 'Supplier payment', 'PO #' || sp.purchase_order_id, su.name, NULL, sp.supplier_id,
                         COALESCE(sp.payment_method, 'CASH'), sp.account_id, sp.amount, '/purchase-orders/' || sp.purchase_order_id
                  FROM supplier_payments sp JOIN suppliers su ON su.id = sp.supplier_id
                  WHERE sp.payment_date BETWEEN :from AND :to
                  UNION ALL
                  SELECT gr.d, 'CASH_PURCHASE', 'Cash purchase', 'PO #' || gr.po_id, su.name, NULL, gr.supplier_id,
                         COALESCE(gr.paid_method, 'CASH'), gr.paid_account_id, ROUND(SUM(gr.value), 2) + ROUND(SUM(gr.value) * 0.18, 2),
                         '/purchase-orders/' || gr.po_id
                  FROM gr JOIN suppliers su ON su.id = gr.supplier_id
                  WHERE gr.payment_type = 'CASH'
                  GROUP BY gr.d, gr.po_id, su.name, gr.supplier_id, gr.paid_method, gr.paid_account_id
                  UNION ALL
                  SELECT sr.return_date, 'CUSTOMER_REFUND', 'Customer refund', sr.return_number, cu.name, s.customer_id, NULL,
                         sr.refund_method, NULL, sr.refunded_amount, '/sales/' || s.id
                  FROM sales_returns sr JOIN sales s ON s.id = sr.sale_id JOIN customers cu ON cu.id = s.customer_id
                  WHERE sr.refunded_amount > 0 AND sr.return_date BETWEEN :from AND :to
                )""";
    }

    private String moneyFilters(Builder b, String alias, boolean customer, boolean supplier) {
        return new Where(b.p)
                .add(b.f.method() != null, alias + ".method = :method")
                .add(b.f.accountId() != null, alias + ".account_id = :accountId")
                .add(b.f.source() != null, alias + ".source = :source")
                .add(customer && b.f.customerId() != null, alias + ".customer_id = :customerId")
                .add(supplier && b.f.supplierId() != null, alias + ".supplier_id = :supplierId").sql();
    }

    private void moneyReceived(Builder b) {
        b.p.addValue("source", b.f.source());
        b.query("WITH " + MONEY_IN + """
                 SELECT m.d AS date, m.source_label AS kind, m.reference, m.party AS from_whom, %s AS method, %s AS account, m.amount,
                        m.link AS _link
                 FROM money_in m LEFT JOIN payment_accounts pa ON pa.id = m.account_id
                 WHERE %s ORDER BY m.d, m.reference""".formatted(methodLabel("m.method"), accountLabel("m.method", "pa"),
                        moneyFilters(b, "m", true, false)),
                date("date", "Date"), text("kind", "What"), text("reference", "Reference"), text("from_whom", "From"),
                text("method", "How"), text("account", "Into"), money("amount", "Amount"));
        byMethodNote(b);
    }

    private void moneyPaid(Builder b) {
        b.p.addValue("source", b.f.source());
        b.query("WITH " + moneyOut() + """
                 SELECT m.d AS date, m.source_label AS kind, m.reference, m.party AS to_whom, %s AS method, %s AS account, m.amount,
                        m.link AS _link
                 FROM money_out m LEFT JOIN payment_accounts pa ON pa.id = m.account_id
                 WHERE %s ORDER BY m.d, m.reference""".formatted(methodLabel("m.method"), accountLabel("m.method", "pa"),
                        moneyFilters(b, "m", false, true)),
                date("date", "Date"), text("kind", "What"), text("reference", "Reference"), text("to_whom", "To"),
                text("method", "How"), text("account", "From"), money("amount", "Amount"));
        byMethodNote(b);
    }

    private static void byMethodNote(Builder b) {
        Map<String, BigDecimal> byMethod = new TreeMap<>();
        for (Map<String, Object> r : b.rows) {
            if (r.get("amount") instanceof Number n) byMethod.merge(String.valueOf(r.get("method")), new BigDecimal(n.toString()), BigDecimal::add);
        }
        if (byMethod.size() > 1) {
            List<String> parts = new ArrayList<>();
            byMethod.forEach((m, v) -> parts.add(m + " " + String.format("%,.2f", v)));
            b.notes.add("By method: " + String.join(" · ", parts) + ".");
        }
    }

    private void cashBook(Builder b) {
        String methodFilter = b.f.method() != null ? "WHERE x.method = :method" : "";
        b.query("WITH " + MONEY_IN + ", " + moneyOut() + """
                 , x AS (
                   SELECT method, account_id, amount AS money_in, 0 AS money_out FROM money_in
                   UNION ALL SELECT method, account_id, 0, amount FROM money_out
                 )
                 SELECT %s AS account, %s AS kind, SUM(x.money_in) AS money_in, SUM(x.money_out) AS money_out,
                        SUM(x.money_in) - SUM(x.money_out) AS net
                 FROM x LEFT JOIN payment_accounts pa ON pa.id = x.account_id
                 %s
                 GROUP BY x.method, x.account_id, pa.provider, pa.account_number
                 ORDER BY CASE x.method WHEN 'CASH' THEN 0 WHEN 'MOBILE_MONEY' THEN 1 ELSE 2 END, account""".formatted(
                        accountLabel("x.method", "pa"), methodLabel("x.method"), methodFilter),
                text("account", "Cashbox / account"), text("kind", "Type"), money("money_in", "Money in"), money("money_out", "Money out"),
                money("net", "Net"));
        b.notes.add("From sales, payments, expenses, purchases and refunds. Moving money between your own accounts (e.g. banking "
                + "the day's cash) isn't a payment, so it is not here — see the Cash Flow report and account ledgers for balances.");
        b.chart("bar", "account", null, "money_in", "Money in", "money_out", "Money out");
    }

    private void debtors(Builder b) {
        String filters = saleFilters(b.f, b.p, "s.sale_date", false) + " AND s.payment_type = 'CREDIT'";
        b.query("WITH " + saleTotalsCte("'COMPLETED'", filters) + SALE_BALANCE + """
                 , open AS (SELECT * FROM bal WHERE balance > 0.005)
                 SELECT cu.name AS customer, cu.phone, COUNT(*) AS invoices,
                        SUM(balance) FILTER (WHERE age <= 30) AS d0_30, SUM(balance) FILTER (WHERE age BETWEEN 31 AND 60) AS d31_60,
                        SUM(balance) FILTER (WHERE age BETWEEN 61 AND 90) AS d61_90, SUM(balance) FILTER (WHERE age > 90) AS d90,
                        SUM(balance) AS owed, MIN(COALESCE(open.invoice_date, open.sale_date)) AS oldest, cu.credit_limit,
                        cu.id AS customer_id
                 FROM open JOIN customers cu ON cu.id = open.customer_id
                 GROUP BY cu.id ORDER BY owed DESC""",
                text("customer", "Customer"), text("phone", "Phone"), count("invoices", "Unpaid invoices"),
                money("d0_30", "0–30 days"), money("d31_60", "31–60 days"), money("d61_90", "61–90 days"), money("d90", "Over 90 days"),
                money("owed", "Total owed"), date("oldest", "Oldest invoice"), moneyNoTotal("credit_limit", "Credit limit"));
        b.notes.add("As of today, by how long each invoice has been unpaid.");
    }

    private void creditors(Builder b) {
        String supplier = b.f.supplierId() != null ? " AND owing.supplier_id = :supplierId" : "";
        b.query("WITH " + CREDITOR_CTE + """
                 , open AS (SELECT owing.*, CURRENT_DATE - owing.order_date AS age FROM owing WHERE owed > 0.005%s)
                 SELECT su.name AS supplier, su.phone, COUNT(*) AS orders,
                        SUM(owed) FILTER (WHERE age <= 30) AS d0_30, SUM(owed) FILTER (WHERE age BETWEEN 31 AND 60) AS d31_60,
                        SUM(owed) FILTER (WHERE age BETWEEN 61 AND 90) AS d61_90, SUM(owed) FILTER (WHERE age > 90) AS d90,
                        SUM(owed) AS owed, MIN(open.order_date) AS oldest, su.id AS supplier_id
                 FROM open JOIN suppliers su ON su.id = open.supplier_id
                 GROUP BY su.id ORDER BY owed DESC""".formatted(supplier),
                text("supplier", "Supplier"), text("phone", "Phone"), count("orders", "Unpaid orders"),
                money("d0_30", "0–30 days"), money("d31_60", "31–60 days"), money("d61_90", "61–90 days"), money("d90", "Over 90 days"),
                money("owed", "Total owed"), date("oldest", "Oldest order"));
        b.notes.add("As of today, by how long each purchase order has been open.");
    }

    private void customerPayments(Builder b) {
        String where = new Where(b.p)
                .add(true, "sp.payment_date BETWEEN :from AND :to")
                .add(b.f.customerId() != null, "s.customer_id = :customerId")
                .add(b.f.method() != null, "sp.payment_method = :method")
                .add(b.f.accountId() != null, "sp.account_id = :accountId").sql();
        b.query("""
                SELECT sp.payment_date AS date, s.invoice_number AS invoice, cu.name AS customer, %s AS method, %s AS account,
                       sp.amount, sp.notes, '/sales/' || s.id AS _link
                FROM sale_payments sp JOIN sales s ON s.id = sp.sale_id JOIN customers cu ON cu.id = s.customer_id
                LEFT JOIN payment_accounts pa ON pa.id = sp.account_id
                WHERE %s ORDER BY sp.payment_date, sp.id""".formatted(methodLabel("sp.payment_method"), accountLabel("sp.payment_method", "pa"), where),
                date("date", "Date"), text("invoice", "Invoice"), text("customer", "Customer"), text("method", "How"),
                text("account", "Into"), money("amount", "Amount"), text("notes", "Notes"));
    }

    private void supplierPayments(Builder b) {
        String where = new Where(b.p)
                .add(true, "sp.payment_date BETWEEN :from AND :to")
                .add(b.f.supplierId() != null, "sp.supplier_id = :supplierId")
                .add(b.f.method() != null, "COALESCE(sp.payment_method, 'CASH') = :method")
                .add(b.f.accountId() != null, "sp.account_id = :accountId").sql();
        b.query("""
                SELECT sp.payment_date AS date, su.name AS supplier, 'PO #' || sp.purchase_order_id AS po, %s AS method, %s AS account,
                       sp.amount, sp.notes, '/purchase-orders/' || sp.purchase_order_id AS _link
                FROM supplier_payments sp JOIN suppliers su ON su.id = sp.supplier_id LEFT JOIN payment_accounts pa ON pa.id = sp.account_id
                WHERE %s ORDER BY sp.payment_date, sp.id""".formatted(methodLabel("COALESCE(sp.payment_method, 'CASH')"),
                        accountLabel("COALESCE(sp.payment_method, 'CASH')", "pa"), where),
                date("date", "Date"), text("supplier", "Supplier"), text("po", "Order"), text("method", "How"), text("account", "From"),
                money("amount", "Amount"), text("notes", "Notes"));
    }

    // ---------- performance ----------

    private static String bucketLabel(String groupBy, String col) {
        return switch (groupBy) {
            case "week" -> "'Week of ' || TO_CHAR(" + col + ", 'DD Mon YYYY')";
            case "month" -> "TO_CHAR(" + col + ", 'Mon YYYY')";
            default -> "TO_CHAR(" + col + ", 'YYYY-MM-DD')";
        };
    }

    private void salesTrend(Builder b) {
        String g = b.f.groupBy();
        String cte = saleTotalsCte("'COMPLETED'", saleFilters(b.f, b.p, "s.sale_date", true));
        b.query("WITH " + cte + """
                 , buckets AS (SELECT generate_series(DATE_TRUNC('%1$s', CAST(:from AS DATE)), CAST(:to AS DATE), INTERVAL '1 %1$s')::date AS start)
                 SELECT %2$s AS period, GREATEST(buckets.start, CAST(:from AS DATE)) AS bucket_start,
                        LEAST((buckets.start + INTERVAL '1 %1$s' - INTERVAL '1 day')::date, CAST(:to AS DATE)) AS bucket_end, COUNT(t.id) AS sales, COALESCE(SUM(t.total), 0) AS total, COALESCE(SUM(t.net), 0) AS net,
                        COALESCE(SUM(t.profit), 0) AS profit, %3$s AS margin
                 FROM buckets LEFT JOIN t ON DATE_TRUNC('%1$s', t.sale_date)::date = buckets.start
                 GROUP BY buckets.start ORDER BY buckets.start""".formatted(g, bucketLabel(g, "buckets.start"), MARGIN),
                text("period", "Period"), count("sales", "Sales"), money("total", "Sold (incl. VAT)"), money("net", "Before VAT"),
                money("profit", "Profit"), percent("margin", "Margin"));
        b.margin("margin", "profit", "net");
        b.chart("line", "period", null, "total", "Sold (incl. VAT)", "profit", "Profit");
    }

    private void purchaseTrend(Builder b) {
        String g = b.f.groupBy();
        b.query("WITH " + goodsReceivedCte(grFilters(b, true)) + """
                 , buckets AS (SELECT generate_series(DATE_TRUNC('%1$s', CAST(:from AS DATE)), CAST(:to AS DATE), INTERVAL '1 %1$s')::date AS start)
                 SELECT %2$s AS period, GREATEST(buckets.start, CAST(:from AS DATE)) AS bucket_start,
                        LEAST((buckets.start + INTERVAL '1 %1$s' - INTERVAL '1 day')::date, CAST(:to AS DATE)) AS bucket_end,
                        COUNT(DISTINCT gr.po_id) AS deliveries, COALESCE(ROUND(SUM(gr.value), 2), 0) AS value,
                        COALESCE(ROUND(SUM(gr.value), 2) + ROUND(SUM(gr.value) * 0.18, 2), 0) AS total
                 FROM buckets LEFT JOIN gr ON DATE_TRUNC('%1$s', gr.d)::date = buckets.start
                 GROUP BY buckets.start ORDER BY buckets.start""".formatted(g, bucketLabel(g, "buckets.start")),
                text("period", "Period"), count("deliveries", "Orders received"), money("value", "Value (excl. VAT)"),
                money("total", "Value (incl. VAT)"));
        b.chart("line", "period", null, "value", "Value received (excl. VAT)");
    }

    private void yearOnYear(Builder b, boolean sales) {
        int year = b.f.year();
        b.p.addValue("yFrom", LocalDate.of(year - 1, 1, 1)).addValue("yTo", LocalDate.of(year, 12, 31))
                .addValue("year", year).addValue("from", LocalDate.of(year - 1, 1, 1)).addValue("to", LocalDate.of(year, 12, 31));
        String source;
        if (sales) {
            String filters = new Where(b.p)
                    .add(true, "s.sale_date BETWEEN :yFrom AND :yTo")
                    .add(b.f.warehouseId() != null, "s.warehouse_id = :warehouseId")
                    .add(b.f.branchId() != null, "w.branch_id = :branchId")
                    .add(b.f.sellerId() != null, "s.created_by = :sellerId").sql();
            source = "WITH " + saleTotalsCte("'COMPLETED'", filters) + ", v AS (SELECT sale_date AS d, total AS amount FROM t)";
        } else {
            source = "WITH " + goodsReceivedCte("a.created_at::date BETWEEN :yFrom AND :yTo"
                    + (b.f.warehouseId() != null ? " AND a.warehouse_id = :warehouseId" : "")
                    + (b.f.supplierId() != null ? " AND po.supplier_id = :supplierId" : ""))
                    + ", v AS (SELECT d, value AS amount FROM gr)";
        }
        b.query(source + """
                 , months AS (SELECT generate_series(1, 12) AS m)
                 SELECT TO_CHAR(MAKE_DATE(:year, months.m, 1), 'Month') AS month,
                        COALESCE(ROUND(SUM(v.amount) FILTER (WHERE EXTRACT(YEAR FROM v.d) = :year), 2), 0) AS this_year,
                        COALESCE(ROUND(SUM(v.amount) FILTER (WHERE EXTRACT(YEAR FROM v.d) = :year - 1), 2), 0) AS last_year
                 FROM months LEFT JOIN v ON EXTRACT(MONTH FROM v.d) = months.m
                 GROUP BY months.m ORDER BY months.m""",
                text("month", "Month"), money("this_year", String.valueOf(year)), money("last_year", String.valueOf(year - 1)));
        // Change and change % worked out here, so the totals row gets them too.
        List<Map<String, Object>> withChange = new ArrayList<>();
        for (Map<String, Object> r : b.rows) {
            Map<String, Object> row = new LinkedHashMap<>(r);
            row.put("month", String.valueOf(r.get("month")).trim());
            BigDecimal now = (BigDecimal) r.get("this_year"), before = (BigDecimal) r.get("last_year");
            row.put("change", now.subtract(before));
            row.put("change_percent", before.signum() == 0 ? null : now.subtract(before).multiply(BigDecimal.valueOf(100)).divide(before, 1, RoundingMode.HALF_UP));
            withChange.add(row);
        }
        b.rows = withChange;
        b.columns = List.of(b.columns.get(0), b.columns.get(1), b.columns.get(2), money("change", "Change"), percent("change_percent", "Change %"));
        b.build(); // fills totals for the sums
        if (b.totals.get("last_year") instanceof BigDecimal before && before.signum() != 0) {
            b.totals.put("change_percent", ((BigDecimal) b.totals.get("change")).multiply(BigDecimal.valueOf(100)).divide(before, 1, RoundingMode.HALF_UP));
        }
        b.chart("bar", "month", null, "last_year", String.valueOf(year - 1), "this_year", String.valueOf(year));
        b.notes.add(sales ? "Completed sales including VAT." : "Goods received at cost, excluding VAT.");
    }

    private void salesTargets(Builder b) {
        int year = b.f.year();
        b.p.addValue("yFrom", LocalDate.of(year, 1, 1)).addValue("yTo", LocalDate.of(year, 12, 31)).addValue("year", year);
        String seller = b.f.sellerId() != null ? "s.created_by = :sellerId" : "TRUE";
        String target = b.f.sellerId() != null ? "st2.user_id = :sellerId" : "st2.user_id IS NULL";
        b.query("WITH " + saleTotalsCte("'COMPLETED'", "s.sale_date BETWEEN :yFrom AND :yTo AND " + seller) + """
                 , months AS (SELECT MAKE_DATE(:year, m, 1) AS start FROM generate_series(1, 12) m)
                 SELECT TO_CHAR(months.start, 'Month YYYY') AS month, tg.amount AS target,
                        COALESCE((SELECT SUM(t.total) FROM t WHERE DATE_TRUNC('month', t.sale_date)::date = months.start), 0) AS actual
                 FROM months LEFT JOIN sales_targets tg ON tg.month = months.start AND %s
                 ORDER BY months.start""".formatted(target.replace("st2.", "tg.")),
                text("month", "Month"), money("target", "Target"), money("actual", "Sold (incl. VAT)"));
        List<Map<String, Object>> rows = new ArrayList<>();
        for (Map<String, Object> r : b.rows) {
            Map<String, Object> row = new LinkedHashMap<>(r);
            row.put("month", String.valueOf(r.get("month")).replaceAll("\\s+", " ").trim());
            BigDecimal t = (BigDecimal) r.get("target"), a = (BigDecimal) r.get("actual");
            if (t != null && t.signum() > 0) {
                row.put("achieved", a.multiply(BigDecimal.valueOf(100)).divide(t, 1, RoundingMode.HALF_UP));
                row.put("short_by", t.subtract(a).max(BigDecimal.ZERO));
            }
            rows.add(row);
        }
        b.rows = rows;
        b.columns = List.of(b.columns.get(0), b.columns.get(1), b.columns.get(2), percent("achieved", "Achieved"), money("short_by", "Short by"));
        b.margin("achieved", "actual", "target");
        b.chart("bar", "month", null, "target", "Target", "actual", "Sold");
        b.notes.add(b.f.sellerId() != null ? "This salesperson's own targets and sales." : "Targets for the whole business. Choose a salesperson to see theirs.");
    }
}

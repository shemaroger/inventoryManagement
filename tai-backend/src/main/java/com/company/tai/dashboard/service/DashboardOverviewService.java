package com.company.tai.dashboard.service;

import com.company.tai.dashboard.dto.DashboardOverviewDto;
import com.company.tai.dashboard.dto.DashboardOverviewDto.CategorySlice;
import com.company.tai.dashboard.dto.DashboardOverviewDto.Kpi;
import com.company.tai.dashboard.dto.DashboardOverviewDto.MonthPoint;
import com.company.tai.dashboard.dto.DashboardOverviewDto.ProductRevenue;
import com.company.tai.dashboard.dto.DashboardOverviewDto.RecentSale;
import com.company.tai.inventory.entity.Product;
import com.company.tai.returns.service.SalesReturnService;
import com.company.tai.sales.entity.PaymentType;
import com.company.tai.sales.entity.Sale;
import com.company.tai.sales.entity.SaleLine;
import com.company.tai.sales.entity.SaleStatus;
import com.company.tai.sales.repository.SaleRepository;
import com.company.tai.sales.service.SaleService;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.*;

@Service
@RequiredArgsConstructor
public class DashboardOverviewService {

    private static final int MAX_CATEGORY_SLICES = 5; // + "Other" — a donut stays readable at <= 6
    private static final int TOP_PRODUCTS = 5;
    private static final int RECENT_SALES = 8;
    private static final LocalDate BEGINNING = LocalDate.of(2000, 1, 1);

    private final SaleRepository saleRepository;
    private final SaleService saleService;
    private final SalesReturnService salesReturnService;

    @Transactional(readOnly = true)
    public DashboardOverviewDto overview(int days) {
        LocalDate end = LocalDate.now();
        LocalDate start = end.minusDays(days - 1L);
        LocalDate prevEnd = start.minusDays(1);
        LocalDate prevStart = prevEnd.minusDays(days - 1L);

        List<Sale> current = completed(start, end);
        List<Sale> previous = completed(prevStart, prevEnd);

        BigDecimal revenue = revenue(current);
        BigDecimal prevRevenue = revenue(previous);
        long customers = current.stream().map(s -> s.getCustomer().getId()).distinct().count();
        long prevCustomers = previous.stream().map(s -> s.getCustomer().getId()).distinct().count();

        return new DashboardOverviewDto(
                days, start, end,
                kpi(revenue, prevRevenue),
                kpi(BigDecimal.valueOf(current.size()), BigDecimal.valueOf(previous.size())),
                kpi(BigDecimal.valueOf(customers), BigDecimal.valueOf(prevCustomers)),
                kpi(average(revenue, current.size()), average(prevRevenue, previous.size())),
                newCustomers(current, start),
                saleRepository.findTopByStatusOrderBySaleDateDesc(SaleStatus.COMPLETED).map(Sale::getSaleDate).orElse(null),
                monthly(end),
                daily(current, start, end),
                statusCounts(start, end),
                topCustomer(current),
                byCategory(current),
                topProducts(current),
                recentSales()
        );
    }

    private List<Sale> completed(LocalDate from, LocalDate to) {
        return saleRepository.findByStatusAndSaleDateBetweenOrderBySaleDateAscIdAsc(SaleStatus.COMPLETED, from, to);
    }

    private BigDecimal revenue(List<Sale> sales) {
        return sales.stream().map(saleService::grandTotal).reduce(BigDecimal.ZERO, BigDecimal::add).setScale(2, RoundingMode.HALF_UP);
    }

    private static BigDecimal average(BigDecimal total, int count) {
        return count == 0 ? BigDecimal.ZERO : total.divide(BigDecimal.valueOf(count), 2, RoundingMode.HALF_UP);
    }

    private static Kpi kpi(BigDecimal current, BigDecimal previous) {
        BigDecimal change = previous.signum() == 0 ? null
                : current.subtract(previous).multiply(BigDecimal.valueOf(100)).divide(previous, 1, RoundingMode.HALF_UP);
        return new Kpi(current, previous, change);
    }

    // Customers whose first-ever completed purchase falls inside the period.
    private int newCustomers(List<Sale> current, LocalDate start) {
        Set<Long> buyersNow = new HashSet<>();
        current.forEach(s -> buyersNow.add(s.getCustomer().getId()));
        Set<Long> boughtBefore = new HashSet<>();
        completed(BEGINNING, start.minusDays(1)).forEach(s -> boughtBefore.add(s.getCustomer().getId()));
        buyersNow.removeAll(boughtBefore);
        return buyersNow.size();
    }

    // The last 12 calendar months including this one, empty months kept so gaps stay visible.
    private List<MonthPoint> monthly(LocalDate end) {
        YearMonth last = YearMonth.from(end);
        YearMonth first = last.minusMonths(11);
        Map<YearMonth, BigDecimal> sales = new TreeMap<>();
        Map<YearMonth, Integer> orders = new TreeMap<>();
        for (Sale sale : completed(first.atDay(1), end)) {
            YearMonth ym = YearMonth.from(sale.getSaleDate());
            sales.merge(ym, saleService.grandTotal(sale), BigDecimal::add);
            orders.merge(ym, 1, Integer::sum);
        }
        List<MonthPoint> points = new ArrayList<>();
        for (YearMonth ym = first; !ym.isAfter(last); ym = ym.plusMonths(1)) {
            points.add(new MonthPoint(ym.toString(), sales.getOrDefault(ym, BigDecimal.ZERO).setScale(2, RoundingMode.HALF_UP),
                    orders.getOrDefault(ym, 0)));
        }
        return points;
    }

    private List<DashboardOverviewDto.DayPoint> daily(List<Sale> sales, LocalDate start, LocalDate end) {
        Map<LocalDate, BigDecimal> totals = new HashMap<>();
        Map<LocalDate, Integer> orders = new HashMap<>();
        Map<LocalDate, Set<Long>> customers = new HashMap<>();
        for (Sale sale : sales) {
            LocalDate d = sale.getSaleDate();
            totals.merge(d, saleService.grandTotal(sale), BigDecimal::add);
            orders.merge(d, 1, Integer::sum);
            customers.computeIfAbsent(d, k -> new HashSet<>()).add(sale.getCustomer().getId());
        }
        List<DashboardOverviewDto.DayPoint> points = new ArrayList<>();
        for (LocalDate d = start; !d.isAfter(end); d = d.plusDays(1)) {
            points.add(new DashboardOverviewDto.DayPoint(d, totals.getOrDefault(d, BigDecimal.ZERO).setScale(2, RoundingMode.HALF_UP),
                    orders.getOrDefault(d, 0), customers.getOrDefault(d, Set.of()).size()));
        }
        return points;
    }

    private DashboardOverviewDto.StatusCounts statusCounts(LocalDate start, LocalDate end) {
        int completed = 0, pending = 0, quotations = 0, cancelled = 0, reversed = 0;
        for (Sale sale : saleRepository.findBySaleDateBetween(start, end)) {
            switch (sale.getStatus()) {
                case COMPLETED -> completed++;
                case CONFIRMED -> pending++;
                case QUOTATION -> quotations++;
                case CANCELLED -> cancelled++;
                case REVERSED -> reversed++;
            }
        }
        return new DashboardOverviewDto.StatusCounts(completed, pending, quotations, cancelled, reversed);
    }

    private DashboardOverviewDto.TopCustomer topCustomer(List<Sale> sales) {
        Map<Long, Object[]> agg = new HashMap<>(); // customerId -> {name, revenue, orders}
        for (Sale sale : sales) {
            agg.merge(sale.getCustomer().getId(), new Object[]{sale.getCustomer().getName(), saleService.grandTotal(sale), 1},
                    (a, b) -> new Object[]{a[0], ((BigDecimal) a[1]).add((BigDecimal) b[1]), (Integer) a[2] + 1});
        }
        return agg.values().stream()
                .max(Comparator.comparing(r -> (BigDecimal) r[1]))
                .map(r -> new DashboardOverviewDto.TopCustomer((String) r[0], ((BigDecimal) r[1]).setScale(2, RoundingMode.HALF_UP), (Integer) r[2]))
                .orElse(null);
    }

    // Net of discounts, excluding VAT — VAT isn't spread per line, and shares are what matter here.
    private List<CategorySlice> byCategory(List<Sale> sales) {
        Map<String, BigDecimal> totals = new HashMap<>();
        for (Sale sale : sales) {
            for (SaleLine line : sale.getLines()) {
                Product p = line.getProduct();
                String name = p.getCategory() != null ? p.getCategory().getName() : "Uncategorized";
                totals.merge(name, lineTotal(line), BigDecimal::add);
            }
        }
        BigDecimal grand = totals.values().stream().reduce(BigDecimal.ZERO, BigDecimal::add);
        if (grand.signum() == 0) return List.of();

        List<Map.Entry<String, BigDecimal>> sorted = totals.entrySet().stream()
                .sorted(Map.Entry.<String, BigDecimal>comparingByValue().reversed()).toList();
        List<CategorySlice> slices = new ArrayList<>();
        BigDecimal other = BigDecimal.ZERO;
        for (int i = 0; i < sorted.size(); i++) {
            if (i < MAX_CATEGORY_SLICES || sorted.size() == MAX_CATEGORY_SLICES + 1) {
                slices.add(slice(sorted.get(i).getKey(), sorted.get(i).getValue(), grand));
            } else {
                other = other.add(sorted.get(i).getValue());
            }
        }
        if (other.signum() > 0) slices.add(slice("Other", other, grand));
        return slices;
    }

    private static CategorySlice slice(String name, BigDecimal value, BigDecimal grand) {
        return new CategorySlice(name, value.setScale(2, RoundingMode.HALF_UP),
                value.multiply(BigDecimal.valueOf(100)).divide(grand, 1, RoundingMode.HALF_UP));
    }

    private List<ProductRevenue> topProducts(List<Sale> sales) {
        Map<Long, Object[]> agg = new HashMap<>(); // productId -> {Product, revenue, qty}
        for (Sale sale : sales) {
            for (SaleLine line : sale.getLines()) {
                agg.merge(line.getProduct().getId(), new Object[]{line.getProduct(), lineTotal(line), line.getQuantity()},
                        (a, b) -> new Object[]{a[0], ((BigDecimal) a[1]).add((BigDecimal) b[1]), ((BigDecimal) a[2]).add((BigDecimal) b[2])});
            }
        }
        return agg.values().stream()
                .sorted((a, b) -> ((BigDecimal) b[1]).compareTo((BigDecimal) a[1]))
                .limit(TOP_PRODUCTS)
                .map(r -> new ProductRevenue(((Product) r[0]).getId(), ((Product) r[0]).getName(),
                        ((BigDecimal) r[1]).setScale(2, RoundingMode.HALF_UP), (BigDecimal) r[2], ((Product) r[0]).getImagePath() != null))
                .toList();
    }

    private List<RecentSale> recentSales() {
        return saleRepository.search(null, null, null, PageRequest.of(0, RECENT_SALES)).stream()
                .map(sale -> {
                    List<SaleLine> lines = sale.getLines();
                    String products = lines.isEmpty() ? "—"
                            : lines.get(0).getProduct().getName() + (lines.size() > 1 ? " +" + (lines.size() - 1) + " more" : "");
                    return new RecentSale(sale.getId(), sale.getInvoiceNumber(), sale.getSaleDate(), sale.getCustomer().getName(),
                            products, saleService.grandTotal(sale).setScale(2, RoundingMode.HALF_UP), status(sale));
                })
                .toList();
    }

    private String status(Sale sale) {
        return switch (sale.getStatus()) {
            case QUOTATION, CONFIRMED -> "PENDING";
            case CANCELLED -> "CANCELLED";
            case REVERSED -> "REVERSED";
            case COMPLETED -> sale.getPaymentType() == PaymentType.CREDIT && salesReturnService.balanceOwed(sale).signum() > 0
                    ? "DUE" : "PAID";
        };
    }

    private static BigDecimal lineTotal(SaleLine line) {
        return line.getUnitPrice()
                .multiply(line.getQuantity())
                .multiply(BigDecimal.ONE.subtract(line.getDiscountPercent().divide(BigDecimal.valueOf(100))));
    }
}

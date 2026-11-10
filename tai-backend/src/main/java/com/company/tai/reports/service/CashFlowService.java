package com.company.tai.reports.service;

import com.company.tai.accounting.entity.Account;
import com.company.tai.accounting.entity.AccountType;
import com.company.tai.accounting.entity.JournalEntry;
import com.company.tai.accounting.entity.JournalEntryLine;
import com.company.tai.accounting.entity.JournalSourceType;
import com.company.tai.accounting.repository.JournalEntryLineRepository;
import com.company.tai.accounting.service.AccountService;
import com.company.tai.reports.dto.CashFlowReportDto;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * Cash-flow statement (direct method), built from the General Ledger like the P&L and balance
 * sheet. "Cash" is every ASSET account coded 10xx (Cash 1000, Bank 1010, and any further bank
 * accounts added in that range).
 *
 * <p>Each journal entry that moves cash is classified by what's on the other side of it:
 * fixed or other long-term assets -> Investing; equity, or liabilities other than trade payables
 * and taxes (i.e. loans) -> Financing; everything else (customers, suppliers, stock, VAT,
 * income and expenses) -> Operating. An entry touching both cash and bank only (a transfer)
 * nets to zero and is left out.
 */
@Service
@RequiredArgsConstructor
public class CashFlowService {

    // Working-capital accounts: movements against these are operating, not investing/financing.
    private static final Set<String> OPERATING_ASSETS = Set.of("1100", "1150", "1200");   // AR, Input VAT, Inventory
    private static final Set<String> OPERATING_LIABILITIES = Set.of("2000", "2100", "2200"); // AP, VAT Payable, Accruals
    private static final String ACCOUNTS_RECEIVABLE = "1100";
    private static final String ACCOUNTS_PAYABLE = "2000";
    private static final String VAT_PAYABLE = "2100";

    private final JournalEntryLineRepository journalEntryLineRepository;
    private final AccountService accountService;

    private enum Activity { OPERATING, INVESTING, FINANCING }

    @Transactional(readOnly = true)
    public CashFlowReportDto cashFlow(LocalDate startDate, LocalDate endDate) {
        List<Account> cashAccounts = accountService.listByType(AccountType.ASSET).stream()
                .filter(a -> a.getCode().startsWith("10"))
                .toList();
        Set<Long> cashIds = cashAccounts.stream().map(Account::getId).collect(Collectors.toSet());

        BigDecimal opening = cashAccounts.stream()
                .map(a -> debitBalance(journalEntryLineRepository.findForLedger(a.getId(), startDate.minusDays(1))))
                .reduce(BigDecimal.ZERO, BigDecimal::add);

        // Every entry in the period that touched a cash account, each once.
        Map<Long, JournalEntry> entries = new LinkedHashMap<>();
        for (Account cash : cashAccounts) {
            for (JournalEntryLine line : journalEntryLineRepository.findByAccountAndDateRange(cash.getId(), startDate, endDate)) {
                entries.putIfAbsent(line.getJournalEntry().getId(), line.getJournalEntry());
            }
        }

        Map<Activity, Map<String, BigDecimal>> buckets = new LinkedHashMap<>();
        for (Activity activity : Activity.values()) buckets.put(activity, new LinkedHashMap<>());

        for (JournalEntry entry : entries.values()) {
            BigDecimal cashDelta = entry.getLines().stream()
                    .filter(l -> cashIds.contains(l.getAccount().getId()))
                    .map(l -> l.getDebitAmount().subtract(l.getCreditAmount()))
                    .reduce(BigDecimal.ZERO, BigDecimal::add);
            if (cashDelta.signum() == 0) continue; // transfer between cash and bank

            List<Account> counterparts = entry.getLines().stream()
                    .map(JournalEntryLine::getAccount)
                    .filter(a -> !cashIds.contains(a.getId()))
                    .toList();
            Activity activity = classify(counterparts);
            String label = activity == Activity.OPERATING ? operatingLabel(entry, counterparts, cashDelta) : nonOperatingLabel(counterparts, activity);
            buckets.get(activity).merge(label, cashDelta, BigDecimal::add);
        }

        CashFlowReportDto.Section operating = section(buckets.get(Activity.OPERATING));
        CashFlowReportDto.Section investing = section(buckets.get(Activity.INVESTING));
        CashFlowReportDto.Section financing = section(buckets.get(Activity.FINANCING));
        BigDecimal netChange = operating.total().add(investing.total()).add(financing.total());

        return new CashFlowReportDto(startDate, endDate,
                cashAccounts.stream().map(a -> a.getCode() + " " + a.getName()).toList(),
                opening, operating, investing, financing, netChange, opening.add(netChange));
    }

    // Investing beats financing beats operating, so e.g. a fixed asset bought partly on a loan
    // still reads as investing.
    private Activity classify(List<Account> counterparts) {
        boolean investing = counterparts.stream().anyMatch(a ->
                a.getAccountType() == AccountType.ASSET && !OPERATING_ASSETS.contains(a.getCode()));
        if (investing) return Activity.INVESTING;
        boolean financing = counterparts.stream().anyMatch(a ->
                a.getAccountType() == AccountType.EQUITY
                        || (a.getAccountType() == AccountType.LIABILITY && !OPERATING_LIABILITIES.contains(a.getCode())));
        return financing ? Activity.FINANCING : Activity.OPERATING;
    }

    private String operatingLabel(JournalEntry entry, List<Account> counterparts, BigDecimal cashDelta) {
        Set<String> codes = counterparts.stream().map(Account::getCode).collect(Collectors.toSet());
        JournalSourceType source = entry.getSourceType();
        if (source == JournalSourceType.SALE) return "Cash sales";
        if (source == JournalSourceType.SALES_RETURN) return "Refunds to customers";
        if (source == JournalSourceType.PURCHASE) return "Cash purchases of stock";
        if (source == JournalSourceType.PURCHASE_RETURN) return "Refunds from suppliers";
        if (source == JournalSourceType.EXPENSE) return "Operating expenses";
        if (codes.contains(ACCOUNTS_RECEIVABLE)) return "Collections from customers";
        if (codes.contains(ACCOUNTS_PAYABLE)) return "Payments to suppliers";
        if (codes.contains(VAT_PAYABLE)) return "VAT paid to / refunded by RRA";
        boolean expense = counterparts.stream().anyMatch(a -> a.getAccountType() == AccountType.EXPENSE);
        if (expense) return "Operating expenses";
        boolean revenue = counterparts.stream().anyMatch(a -> a.getAccountType() == AccountType.REVENUE);
        if (revenue) return "Other income";
        return cashDelta.signum() > 0 ? "Other operating receipts" : "Other operating payments";
    }

    private String nonOperatingLabel(List<Account> counterparts, Activity activity) {
        return counterparts.stream()
                .filter(a -> activity == Activity.INVESTING
                        ? a.getAccountType() == AccountType.ASSET && !OPERATING_ASSETS.contains(a.getCode())
                        : a.getAccountType() == AccountType.EQUITY || a.getAccountType() == AccountType.LIABILITY)
                .map(Account::getName)
                .findFirst()
                .orElse(activity == Activity.INVESTING ? "Investing activity" : "Financing activity");
    }

    private CashFlowReportDto.Section section(Map<String, BigDecimal> bucket) {
        List<CashFlowReportDto.Line> lines = bucket.entrySet().stream()
                .filter(e -> e.getValue().signum() != 0)
                .map(e -> new CashFlowReportDto.Line(e.getKey(), e.getValue()))
                .toList();
        BigDecimal total = lines.stream().map(CashFlowReportDto.Line::amount).reduce(BigDecimal.ZERO, BigDecimal::add);
        return new CashFlowReportDto.Section(lines, total);
    }

    private BigDecimal debitBalance(List<JournalEntryLine> lines) {
        return lines.stream().map(l -> l.getDebitAmount().subtract(l.getCreditAmount())).reduce(BigDecimal.ZERO, BigDecimal::add);
    }
}

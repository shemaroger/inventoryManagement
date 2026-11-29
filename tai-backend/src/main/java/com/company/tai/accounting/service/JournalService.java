package com.company.tai.accounting.service;

import com.company.tai.accounting.dto.*;
import com.company.tai.accounting.entity.Account;
import com.company.tai.accounting.entity.AccountType;
import com.company.tai.accounting.entity.JournalEntry;
import com.company.tai.accounting.entity.JournalEntryLine;
import com.company.tai.accounting.entity.JournalSourceType;
import com.company.tai.accounting.repository.JournalEntryLineRepository;
import com.company.tai.accounting.repository.JournalEntryRepository;
import com.company.tai.common.exception.BusinessRuleException;
import com.company.tai.common.exception.ResourceNotFoundException;
import com.company.tai.common.tax.VatConstants;
import com.company.tai.inventory.entity.AdjustmentType;
import com.company.tai.inventory.entity.StockAdjustment;
import com.company.tai.purchasing.entity.PurchaseOrder;
import com.company.tai.purchasing.entity.PurchasePaymentType;
import com.company.tai.purchasing.entity.SupplierPayment;
import com.company.tai.returns.entity.PurchaseReturn;
import com.company.tai.returns.entity.RefundMethod;
import com.company.tai.returns.entity.ReturnedItemCondition;
import com.company.tai.returns.entity.SalesReturn;
import com.company.tai.returns.entity.SalesReturnLine;
import com.company.tai.sales.entity.PaymentType;
import com.company.tai.sales.entity.Sale;
import com.company.tai.sales.entity.SaleLine;
import com.company.tai.sales.entity.SalePayment;
import com.company.tai.sales.entity.SalePaymentMethod;
import com.company.tai.user.entity.User;
import com.company.tai.user.repository.UserRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;

// The single place double-entry postings happen — SaleService, PurchaseOrderService,
// SalePaymentService, and SupplierPaymentService call into this rather than building journal
// entries themselves, so the balanced-entry invariant only has to be enforced in one place.
@Service
@RequiredArgsConstructor
public class JournalService {

    private static final String CASH = "1000";
    private static final String BANK = "1010";
    private static final String ACCOUNTS_RECEIVABLE = "1100";
    private static final String INPUT_VAT = "1150";
    private static final String INVENTORY = "1200";
    private static final String ACCOUNTS_PAYABLE = "2000";
    private static final String VAT_PAYABLE = "2100";
    private static final String SALES_REVENUE = "4000";
    private static final String SALES_RETURNS = "4100";
    private static final String COST_OF_GOODS_SOLD = "5000";
    private static final String INVENTORY_SHRINKAGE = "5200";
    private static final String INVENTORY_REVALUATION = "5210";
    private static final String RETAINED_EARNINGS = "3100";

    // These two adjustment types move stock between warehouses but never change the total
    // quantity Mapleco owns — so they have zero net accounting effect and are never posted.
    private static final java.util.Set<AdjustmentType> NO_LEDGER_EFFECT =
            java.util.Set.of(AdjustmentType.TRANSFER_IN, AdjustmentType.TRANSFER_OUT);
    private static final java.util.Set<AdjustmentType> INCREASING_TYPES =
            java.util.Set.of(AdjustmentType.INCREASE, AdjustmentType.RECOUNT, AdjustmentType.RETURN_IN);

    private final JournalEntryRepository journalEntryRepository;
    private final JournalEntryLineRepository journalEntryLineRepository;
    private final AccountService accountService;
    private final UserRepository userRepository;

    @Transactional(readOnly = true)
    public Page<JournalEntryDto> search(Long accountId, JournalSourceType sourceType, LocalDate startDate, LocalDate endDate, String searchText, Pageable pageable) {
        return journalEntryRepository.search(accountId, sourceType, startDate, endDate, searchText, pageable).map(this::toDto);
    }

    @Transactional(readOnly = true)
    public JournalEntryDto getById(Long id) {
        return toDto(findOrThrow(id));
    }

    @Transactional
    public JournalEntryDto createManualEntry(CreateJournalEntryRequest request) {
        assertPeriodOpen(request.entryDate());
        List<JournalEntryLine> lines = buildLines(request.lines());
        JournalEntry entry = persistBalanced(request.entryDate(), request.description(), request.reference(),
                JournalSourceType.MANUAL, null, lines);
        return toDto(entry);
    }

    // A business expense (see ExpenseService): the category goes up by the amount before VAT,
    // Input VAT by the reclaimed VAT, and Cash or Bank (mobile money and transfers) goes down by
    // what was paid. Linked to the expense through sourceId.
    @Transactional
    public JournalEntry postExpenseEntry(LocalDate date, String description, String reference, Long expenseId,
                                         Account category, BigDecimal amount, BigDecimal vatAmount, boolean paidInCash) {
        assertPeriodOpen(date);
        List<JournalEntryLine> lines = new ArrayList<>();
        lines.add(debitLine(category, amount.subtract(vatAmount)));
        if (vatAmount.signum() > 0) lines.add(debitLine(accountService.findByCode(INPUT_VAT), vatAmount));
        lines.add(creditLine(accountService.findByCode(paidInCash ? CASH : BANK), amount));
        return persistBalanced(date, description, reference, JournalSourceType.EXPENSE, expenseId, lines);
    }

    // Undoes an expense's entry when the expense is voided.
    @Transactional
    public JournalEntry reverseExpenseEntry(JournalEntry original, String reason) {
        LocalDate date = LocalDate.now();
        assertPeriodOpen(date);
        if (journalEntryRepository.findByReversesEntryId(original.getId()).isPresent()) {
            throw new BusinessRuleException("Journal entry #" + original.getId() + " was already reversed");
        }
        return persistBalanced(date, "Void of " + original.getReference() + " (" + original.getDescription() + "): " + reason.trim(),
                "Void of " + original.getReference(), JournalSourceType.REVERSAL, original.getId(), swapped(original),
                original);
    }

    // An entry built elsewhere (fixed assets): checked for a closed period, then balanced as usual.
    @Transactional
    public JournalEntry postEntry(LocalDate date, String description, String reference, JournalSourceType sourceType,
                                  Long sourceId, List<JournalEntryLine> lines) {
        assertPeriodOpen(date);
        return persistBalanced(date, description, reference, sourceType, sourceId,
                lines.stream().filter(l -> l.getDebitAmount().signum() != 0 || l.getCreditAmount().signum() != 0)
                        .collect(java.util.stream.Collectors.toCollection(ArrayList::new)));
    }

    // Reverses an entry made by another module (e.g. a fixed asset registered by mistake).
    @Transactional
    public JournalEntry reverseOwnedEntry(JournalEntry original, String reason) {
        LocalDate date = LocalDate.now();
        assertPeriodOpen(date);
        return persistBalanced(date, "Void of " + original.getReference() + ": " + reason.trim(),
                "Void of " + original.getReference(), JournalSourceType.REVERSAL, original.getId(), swapped(original), original);
    }

    public static JournalEntryLine debit(Account account, BigDecimal amount) {
        return JournalEntryLine.builder().account(account).debitAmount(amount).creditAmount(BigDecimal.ZERO).build();
    }

    public static JournalEntryLine credit(Account account, BigDecimal amount) {
        return JournalEntryLine.builder().account(account).debitAmount(BigDecimal.ZERO).creditAmount(amount).build();
    }

    // A product's cost price changed while it was in stock: the stock is revalued so the
    // Inventory account still equals stock × cost price. Up: Inventory up against Inventory
    // Revaluation (a gain); down: the reverse (a loss).
    @Transactional
    public void postInventoryRevaluation(String productName, BigDecimal quantity, BigDecimal oldCost, BigDecimal newCost) {
        BigDecimal change = newCost.subtract(oldCost).multiply(quantity).setScale(2, java.math.RoundingMode.HALF_UP);
        if (change.signum() == 0) return;
        Account inventory = accountService.findByCode(INVENTORY);
        Account revaluation = accountService.findByCode(INVENTORY_REVALUATION);
        List<JournalEntryLine> lines = change.signum() > 0
                ? List.of(debitLine(inventory, change), creditLine(revaluation, change))
                : List.of(debitLine(revaluation, change.negate()), creditLine(inventory, change.negate()));
        postEntry(LocalDate.now(), "Cost price of " + productName + " changed " + oldCost.toPlainString() + " → " + newCost.toPlainString()
                        + " (" + quantity.stripTrailingZeros().toPlainString() + " in stock)",
                "Revaluation", JournalSourceType.ADJUSTMENT, null, new ArrayList<>(lines));
    }

    // Nothing may be dated on or before the end of the last closed period.
    public void assertPeriodOpen(LocalDate date) {
        journalEntryRepository.findLatestClosingDate().ifPresent(closedThrough -> {
            if (!date.isAfter(closedThrough)) {
                throw new BusinessRuleException("The books are closed through " + closedThrough + " — use a date after that");
            }
        });
    }

    private List<JournalEntryLine> swapped(JournalEntry original) {
        return new ArrayList<>(original.getLines().stream()
                .map(l -> JournalEntryLine.builder()
                        .account(l.getAccount())
                        .debitAmount(l.getCreditAmount())
                        .creditAmount(l.getDebitAmount())
                        .build())
                .toList());
    }

    // An expense's entry is undone by voiding the expense, so the two stay in step.
    private static boolean ownedByExpense(JournalEntry entry) {
        return entry.getSourceType() == JournalSourceType.EXPENSE && entry.getSourceId() != null;
    }

    // Period-end closing: zeroes every Revenue/Expense account's movement for the period into
    // Retained Earnings, so "current earnings" becomes a real posted balance instead of a live
    // recomputation — this is what ReportService.balanceSheet()'s "currentEarnings" line
    // approximates on the fly for periods that haven't been closed yet. Idempotent: re-running
    // this for an already-closed period is rejected rather than double-posting.
    @Transactional
    public JournalEntryDto closePeriod(LocalDate startDate, LocalDate endDate) {
        String reference = "Period close " + startDate + " to " + endDate;
        if (journalEntryRepository.existsByReference(reference)) {
            throw new BusinessRuleException("Period " + startDate + " to " + endDate + " has already been closed");
        }

        List<JournalEntryLine> lines = new ArrayList<>();
        BigDecimal netIncome = BigDecimal.ZERO;

        for (Account account : accountService.listByType(AccountType.REVENUE)) {
            BigDecimal balance = accountPeriodBalance(account.getId(), startDate, endDate, false);
            if (balance.compareTo(BigDecimal.ZERO) == 0) continue;
            lines.add(balance.compareTo(BigDecimal.ZERO) > 0 ? debitLine(account, balance) : creditLine(account, balance.abs()));
            netIncome = netIncome.add(balance);
        }
        for (Account account : accountService.listByType(AccountType.EXPENSE)) {
            BigDecimal balance = accountPeriodBalance(account.getId(), startDate, endDate, true);
            if (balance.compareTo(BigDecimal.ZERO) == 0) continue;
            lines.add(balance.compareTo(BigDecimal.ZERO) > 0 ? creditLine(account, balance) : debitLine(account, balance.abs()));
            netIncome = netIncome.subtract(balance);
        }

        if (lines.isEmpty()) {
            throw new BusinessRuleException("No Revenue or Expense activity to close for " + startDate + " to " + endDate);
        }

        Account retainedEarnings = accountService.findByCode(RETAINED_EARNINGS);
        if (netIncome.compareTo(BigDecimal.ZERO) > 0) {
            lines.add(creditLine(retainedEarnings, netIncome));
        } else if (netIncome.compareTo(BigDecimal.ZERO) < 0) {
            lines.add(debitLine(retainedEarnings, netIncome.abs()));
        }

        JournalEntry entry = persistBalanced(endDate,
                "Period close " + startDate + " to " + endDate + " (net income " + netIncome + ")",
                reference, JournalSourceType.CLOSING, null, lines);
        return toDto(entry);
    }

    private BigDecimal accountPeriodBalance(Long accountId, LocalDate startDate, LocalDate endDate, boolean debitNormal) {
        List<JournalEntryLine> lines = journalEntryLineRepository.findTradingByAccountAndDateRange(accountId, startDate, endDate);
        BigDecimal totalDebit = lines.stream().map(JournalEntryLine::getDebitAmount).reduce(BigDecimal.ZERO, BigDecimal::add);
        BigDecimal totalCredit = lines.stream().map(JournalEntryLine::getCreditAmount).reduce(BigDecimal.ZERO, BigDecimal::add);
        return debitNormal ? totalDebit.subtract(totalCredit) : totalCredit.subtract(totalDebit);
    }

    // Only entries nothing else depends on can be reversed here. Automatic entries mirror a
    // document (a sale, a receipt, a stock movement, a return) whose stock, customer balance or
    // invoice would be left disagreeing with the ledger — those are corrected through the document.
    private static final java.util.Set<JournalSourceType> REVERSIBLE = java.util.EnumSet.of(JournalSourceType.MANUAL, JournalSourceType.EXPENSE);

    @Transactional
    public JournalEntryDto reverse(Long id, ReverseJournalEntryRequest request) {
        // Locked so two people can't reverse the same entry at once (the UNIQUE constraint would
        // also stop it, but as a 500 rather than a clear message).
        JournalEntry original = journalEntryRepository.findByIdForUpdate(id)
                .orElseThrow(() -> new ResourceNotFoundException("Journal entry not found with id: " + id));

        if (!REVERSIBLE.contains(original.getSourceType())) {
            throw new BusinessRuleException(notReversibleReason(original));
        }
        if (ownedByExpense(original)) {
            throw new BusinessRuleException("This entry belongs to expense " + original.getReference()
                    + " — void the expense on the Expenses page instead");
        }
        journalEntryRepository.findByReversesEntryId(id).ifPresent(existing -> {
            throw new BusinessRuleException("Journal entry #" + id + " was already reversed by entry #" + existing.getId());
        });

        LocalDate date = request.reversalDate() != null ? request.reversalDate() : LocalDate.now();
        if (date.isBefore(original.getEntryDate())) {
            throw new BusinessRuleException("A reversal can't be dated before the entry it reverses (" + original.getEntryDate() + ")");
        }
        if (date.isAfter(LocalDate.now())) {
            throw new BusinessRuleException("Reversal date " + date + " cannot be in the future");
        }
        journalEntryRepository.findLatestClosingDate().ifPresent(closedThrough -> {
            if (!date.isAfter(closedThrough)) {
                throw new BusinessRuleException("The books are closed through " + closedThrough + " — date the reversal after that");
            }
        });

        List<JournalEntryLine> lines = swapped(original);
        JournalEntry reversal = persistBalanced(date,
                "Reversal of #" + original.getId() + " (" + original.getDescription() + "): " + request.reason().trim(),
                "Reversal of JE #" + original.getId(), JournalSourceType.REVERSAL, original.getId(), lines,
                original);
        return toDto(reversal);
    }

    private String notReversibleReason(JournalEntry entry) {
        return switch (entry.getSourceType()) {
            case SALE -> "This entry was posted by a sale — reverse the sale itself (or record a return) instead";
            case PURCHASE -> "This entry was posted by a goods receipt — record a return to the supplier instead";
            case PAYMENT -> "This entry was posted by a recorded payment — it can't be reversed from the journal";
            case ADJUSTMENT -> "This entry was posted by a stock adjustment — record a correcting stock adjustment instead";
            case SALES_RETURN, PURCHASE_RETURN -> "This entry was posted by a return and can't be reversed from the journal";
            case CLOSING -> "Period-closing entries can't be reversed";
            case ASSET -> "This entry was posted by a fixed asset — void or dispose of the asset on the Fixed Assets page instead";
            case DEPRECIATION -> "Depreciation is posted from the fixed asset register and can't be reversed from the journal";
            case VAT_SETTLEMENT -> "This is a VAT payment recorded from the VAT report and can't be reversed from the journal";
            case REVERSAL -> "This entry is itself a reversal — post a new manual entry if the original was right after all";
            default -> "Only manual entries and cash expenses can be reversed from the journal";
        };
    }

    // Debit Cash/AR for the sale total, credit Sales Revenue; separately debit COGS and credit
    // Inventory for the cost basis of goods sold — all four lines in ONE journal entry, so the
    // balanced-entry check naturally covers both halves of the transaction together. Called from
    // within SaleService.complete()'s own @Transactional so a posting failure rolls back the
    // sale completion too, rather than leaving stock moved with no matching accounting record.
    public void postSaleEntry(Sale sale) {
        Account revenueAccount = accountService.findByCode(SALES_REVENUE);
        // A cash sale paid by mobile money or bank transfer lands in Bank, not the cash drawer.
        String receivingCode = sale.getPaymentType() != PaymentType.CASH ? ACCOUNTS_RECEIVABLE
                : sale.getDepositMethod() == null || sale.getDepositMethod() == SalePaymentMethod.CASH ? CASH : BANK;
        Account receivingAccount = accountService.findByCode(receivingCode);

        // VAT-exclusive subtotal is what's actually recognized as revenue; the 18% on top is
        // never Mapleco's income — it's collected on RRA's behalf, so it credits VAT Payable
        // instead of Sales Revenue. Cash/AR is still debited for the full VAT-inclusive amount,
        // since that's what the customer actually pays/owes.
        BigDecimal subtotal = sale.getLines().stream().map(this::saleLineTotal).reduce(BigDecimal.ZERO, BigDecimal::add);
        BigDecimal vatAmount = VatConstants.vatOn(subtotal);
        BigDecimal grandTotal = subtotal.add(vatAmount);
        BigDecimal cogsTotal = sale.getLines().stream()
                .map(l -> (l.getUnitCost() != null ? l.getUnitCost() : l.getProduct().getCostPrice()).multiply(l.getQuantity()))
                .reduce(BigDecimal.ZERO, BigDecimal::add);

        List<JournalEntryLine> lines = new ArrayList<>();
        if (sale.getPaymentType() == PaymentType.CASH && !sale.getPaidWith().isEmpty()) {
            // Split payment: the cash part to Cash, mobile money and bank transfers to Bank.
            BigDecimal toCash = BigDecimal.ZERO, toBank = BigDecimal.ZERO;
            for (var part : sale.getPaidWith()) {
                if (part.getMethod() == SalePaymentMethod.CASH) toCash = toCash.add(part.getAmount());
                else toBank = toBank.add(part.getAmount());
            }
            if (toCash.signum() > 0) lines.add(debitLine(accountService.findByCode(CASH), toCash));
            if (toBank.signum() > 0) lines.add(debitLine(accountService.findByCode(BANK), toBank));
        } else {
            lines.add(debitLine(receivingAccount, grandTotal));
        }
        lines.add(creditLine(revenueAccount, subtotal));
        if (vatAmount.compareTo(BigDecimal.ZERO) > 0) {
            lines.add(creditLine(accountService.findByCode(VAT_PAYABLE), vatAmount));
        }
        if (cogsTotal.compareTo(BigDecimal.ZERO) > 0) {
            lines.add(debitLine(accountService.findByCode(COST_OF_GOODS_SOLD), cogsTotal));
            lines.add(creditLine(accountService.findByCode(INVENTORY), cogsTotal));
        }

        persistBalanced(sale.getSaleDate(), "Sale #" + sale.getId(), "Sale #" + sale.getId(), JournalSourceType.SALE, sale.getId(), lines);
    }

    // Debit Inventory for the net value actually received in this receive() call, and debit
    // Input VAT for the 18% Mapleco paid the supplier and can reclaim — the supplier invoice
    // covers both, so the credit side (Cash or Accounts Payable) is the VAT-inclusive total.
    // One entry per receive() call, not per PO, since a PO can be received in multiple batches
    // and each batch is its own dated accounting event — mirrors how the Daily Purchases report
    // already groups receipts.
    public void postPurchaseReceiptEntry(PurchaseOrder po, BigDecimal receivedValue) {
        if (receivedValue.compareTo(BigDecimal.ZERO) <= 0) return;

        Account inventoryAccount = accountService.findByCode(INVENTORY);
        Account inputVatAccount = accountService.findByCode(INPUT_VAT);
        // Credit terms: owed to the supplier. Cash terms: paid now — from Cash, or from Bank for
        // mobile money and bank transfers.
        Account creditAccount = accountService.findByCode(po.getPaymentType() != PurchasePaymentType.CASH ? ACCOUNTS_PAYABLE
                : po.getPaidMethod() == null || po.getPaidMethod() == SalePaymentMethod.CASH ? CASH : BANK);

        BigDecimal vatAmount = VatConstants.vatOn(receivedValue);
        BigDecimal invoiceTotal = receivedValue.add(vatAmount);

        List<JournalEntryLine> lines = List.of(
                debitLine(inventoryAccount, receivedValue),
                debitLine(inputVatAccount, vatAmount),
                creditLine(creditAccount, invoiceTotal)
        );
        persistBalanced(LocalDate.now(), "Goods received — PO #" + po.getId(), "PO #" + po.getId(),
                JournalSourceType.PURCHASE, po.getId(), lines);
    }

    // Covers every stock movement NOT already accounted for by a Sale completion or a PO
    // receipt — DAMAGE, LOST, RECOUNT, and ad-hoc manual corrections made via
    // POST /api/stock/adjustments. Without this, those movements change StockItem.quantity
    // (and therefore the Dashboard's/Analytics' stock-value figures) with no matching ledger
    // entry, silently drifting Inventory's book balance away from real stock value. Transfers
    // are deliberately excluded — moving stock between warehouses doesn't change how much
    // Mapleco owns in total, so there is nothing to post.
    public void postStockAdjustmentEntry(StockAdjustment adjustment) {
        if (NO_LEDGER_EFFECT.contains(adjustment.getAdjustmentType())) return;

        // A recount stores the signed difference: positive = stock found, negative = missing.
        BigDecimal quantity = adjustment.getQuantity();
        boolean increasing = adjustment.getAdjustmentType() == AdjustmentType.RECOUNT
                ? quantity.signum() > 0
                : INCREASING_TYPES.contains(adjustment.getAdjustmentType());
        BigDecimal value = quantity.abs().multiply(adjustment.getProduct().getCostPrice());
        if (value.compareTo(BigDecimal.ZERO) <= 0) return;

        Account inventoryAccount = accountService.findByCode(INVENTORY);
        Account shrinkageAccount = accountService.findByCode(INVENTORY_SHRINKAGE);

        List<JournalEntryLine> lines = increasing
                ? List.of(debitLine(inventoryAccount, value), creditLine(shrinkageAccount, value))
                : List.of(debitLine(shrinkageAccount, value), creditLine(inventoryAccount, value));

        String description = adjustment.getAdjustmentType() + " — " + adjustment.getProduct().getName()
                + " (" + adjustment.getWarehouse().getName() + ")"
                + (adjustment.getReason() != null ? ": " + adjustment.getReason() : "");

        persistBalanced(LocalDate.now(), description, null, JournalSourceType.ADJUSTMENT, adjustment.getId(), lines);
    }

    // Mirror image of postSaleEntry() for the returned portion: the net value is debited to the
    // Sales Returns contra-revenue account (not straight to Sales Revenue, so the P&L still shows
    // gross sales and returns separately), output VAT on it is no longer owed to RRA, and the
    // customer is repaid (Cash/Bank) or credited (Accounts Receivable). The cost side reverses
    // COGS: goods back on the shelf go to Inventory, damaged goods are written off to Shrinkage.
    public void postSalesReturnEntry(SalesReturn salesReturn) {
        List<JournalEntryLine> lines = new ArrayList<>();
        lines.add(debitLine(accountService.findByCode(SALES_RETURNS), salesReturn.getSubtotal()));
        if (salesReturn.getVatAmount().compareTo(BigDecimal.ZERO) > 0) {
            lines.add(debitLine(accountService.findByCode(VAT_PAYABLE), salesReturn.getVatAmount()));
        }
        // Usually one of these two is zero; a reversal of a part-paid CREDIT sale uses both.
        if (salesReturn.getCreditedAmount().compareTo(BigDecimal.ZERO) > 0) {
            lines.add(creditLine(accountService.findByCode(ACCOUNTS_RECEIVABLE), salesReturn.getCreditedAmount()));
        }
        if (salesReturn.getRefundedAmount().compareTo(BigDecimal.ZERO) > 0) {
            lines.add(creditLine(settlementAccount(salesReturn.getRefundMethod(), ACCOUNTS_RECEIVABLE), salesReturn.getRefundedAmount()));
        }

        BigDecimal restockedCost = BigDecimal.ZERO;
        BigDecimal damagedCost = BigDecimal.ZERO;
        for (SalesReturnLine line : salesReturn.getLines()) {
            BigDecimal cost = line.getProduct().getCostPrice().multiply(line.getQuantity()).setScale(2, java.math.RoundingMode.HALF_UP);
            if (line.getCondition() == ReturnedItemCondition.RESTOCK) restockedCost = restockedCost.add(cost);
            else damagedCost = damagedCost.add(cost);
        }
        BigDecimal totalCost = restockedCost.add(damagedCost);
        if (totalCost.compareTo(BigDecimal.ZERO) > 0) {
            if (restockedCost.compareTo(BigDecimal.ZERO) > 0) lines.add(debitLine(accountService.findByCode(INVENTORY), restockedCost));
            if (damagedCost.compareTo(BigDecimal.ZERO) > 0) lines.add(debitLine(accountService.findByCode(INVENTORY_SHRINKAGE), damagedCost));
            lines.add(creditLine(accountService.findByCode(COST_OF_GOODS_SOLD), totalCost));
        }

        Sale sale = salesReturn.getSale();
        String saleRef = sale.getInvoiceNumber() != null ? sale.getInvoiceNumber() : "Sale #" + sale.getId();
        String kind = salesReturn.isReversal() ? "Sale reversal " : "Customer return ";
        persistBalanced(salesReturn.getReturnDate(), kind + salesReturn.getReturnNumber() + " — " + saleRef,
                salesReturn.getReturnNumber(), JournalSourceType.SALES_RETURN, salesReturn.getId(), lines);
    }

    // Mirror image of postPurchaseReceiptEntry() for the returned portion: Inventory and Input
    // VAT come back off at the PO's unit cost, and the supplier either refunds us (Cash/Bank) or
    // reduces what we owe them (Accounts Payable).
    public void postPurchaseReturnEntry(PurchaseReturn purchaseReturn) {
        List<JournalEntryLine> lines = new ArrayList<>();
        lines.add(debitLine(settlementAccount(purchaseReturn.getRefundMethod(), ACCOUNTS_PAYABLE), purchaseReturn.getTotalAmount()));
        lines.add(creditLine(accountService.findByCode(INVENTORY), purchaseReturn.getSubtotal()));
        if (purchaseReturn.getVatAmount().compareTo(BigDecimal.ZERO) > 0) {
            lines.add(creditLine(accountService.findByCode(INPUT_VAT), purchaseReturn.getVatAmount()));
        }

        PurchaseOrder po = purchaseReturn.getPurchaseOrder();
        persistBalanced(purchaseReturn.getReturnDate(), "Return to supplier " + purchaseReturn.getReturnNumber() + " — PO #" + po.getId(),
                purchaseReturn.getReturnNumber(), JournalSourceType.PURCHASE_RETURN, purchaseReturn.getId(), lines);
    }

    private Account settlementAccount(RefundMethod method, String accountCreditCode) {
        return switch (method) {
            case CASH -> accountService.findByCode(CASH);
            case MOBILE_MONEY, BANK_TRANSFER -> accountService.findByCode(BANK);
            case ACCOUNT_CREDIT -> accountService.findByCode(accountCreditCode);
        };
    }

    // Only meaningful for a CREDIT sale — a CASH sale already recognized the full amount to
    // Cash at completion, so there is no Accounts Receivable balance left to clear.
    public void postSalePaymentEntry(SalePayment payment) {
        Sale sale = payment.getSale();
        if (sale.getPaymentType() != PaymentType.CREDIT) return;

        Account receivableAccount = accountService.findByCode(ACCOUNTS_RECEIVABLE);
        Account cashOrBankAccount = accountService.findByCode(payment.getPaymentMethod() == SalePaymentMethod.CASH ? CASH : BANK);

        List<JournalEntryLine> lines = List.of(
                debitLine(cashOrBankAccount, payment.getAmount()),
                creditLine(receivableAccount, payment.getAmount())
        );
        persistBalanced(payment.getPaymentDate(), "Payment received — Sale #" + sale.getId(), "Sale #" + sale.getId(),
                JournalSourceType.PAYMENT, sale.getId(), lines);
    }

    // Only meaningful when the originating PO was on CREDIT terms — a CASH PO never created an
    // Accounts Payable balance, so there is nothing here to clear. SupplierPayment has no
    // payment-method field (unlike SalePayment), so this always clears against Cash.
    public void postSupplierPaymentEntry(SupplierPayment payment) {
        PurchaseOrder po = payment.getPurchaseOrder();
        if (po == null || po.getPaymentType() != PurchasePaymentType.CREDIT) return;

        Account payableAccount = accountService.findByCode(ACCOUNTS_PAYABLE);
        Account cashAccount = accountService.findByCode(
                payment.getPaymentMethod() == null || payment.getPaymentMethod() == SalePaymentMethod.CASH ? CASH : BANK);

        List<JournalEntryLine> lines = List.of(
                debitLine(payableAccount, payment.getAmount()),
                creditLine(cashAccount, payment.getAmount())
        );
        persistBalanced(payment.getPaymentDate(), "Payment to supplier — PO #" + po.getId(), "PO #" + po.getId(),
                JournalSourceType.PAYMENT, po.getId(), lines);
    }

    private BigDecimal saleLineTotal(SaleLine line) {
        return line.getUnitPrice()
                .multiply(line.getQuantity())
                .multiply(BigDecimal.ONE.subtract(line.getDiscountPercent().divide(BigDecimal.valueOf(100))));
    }

    private JournalEntryLine debitLine(Account account, BigDecimal amount) {
        return JournalEntryLine.builder().account(account).debitAmount(amount).creditAmount(BigDecimal.ZERO).build();
    }

    private JournalEntryLine creditLine(Account account, BigDecimal amount) {
        return JournalEntryLine.builder().account(account).debitAmount(BigDecimal.ZERO).creditAmount(amount).build();
    }

    private List<JournalEntryLine> buildLines(List<JournalEntryLineRequest> requests) {
        List<JournalEntryLine> lines = new ArrayList<>();
        for (JournalEntryLineRequest req : requests) {
            boolean hasDebit = req.debitAmount().compareTo(BigDecimal.ZERO) > 0;
            boolean hasCredit = req.creditAmount().compareTo(BigDecimal.ZERO) > 0;
            if (hasDebit == hasCredit) {
                throw new BusinessRuleException("Each journal entry line must have exactly one of debit or credit set (account id " + req.accountId() + ")");
            }
            Account account = accountService.findOrThrow(req.accountId());
            if (!account.isActive()) {
                throw new BusinessRuleException("Account " + account.getCode() + " (" + account.getName()
                        + ") is inactive and cannot be posted to");
            }
            lines.add(JournalEntryLine.builder()
                    .account(account)
                    .debitAmount(req.debitAmount())
                    .creditAmount(req.creditAmount())
                    .build());
        }
        return lines;
    }

    // The one place the balanced-entry invariant is enforced — every path that creates a
    // JournalEntry (manual or automatic) funnels through here, and nothing is saved to the
    // database until debits and credits are confirmed equal.
    @Transactional
    JournalEntry persistBalanced(LocalDate entryDate, String description, String reference,
                                  JournalSourceType sourceType, Long sourceId, List<JournalEntryLine> lines) {
        return persistBalanced(entryDate, description, reference, sourceType, sourceId, lines, null);
    }

    private JournalEntry persistBalanced(LocalDate entryDate, String description, String reference,
                                         JournalSourceType sourceType, Long sourceId, List<JournalEntryLine> lines,
                                         JournalEntry reverses) {
        BigDecimal totalDebit = lines.stream().map(JournalEntryLine::getDebitAmount).reduce(BigDecimal.ZERO, BigDecimal::add);
        BigDecimal totalCredit = lines.stream().map(JournalEntryLine::getCreditAmount).reduce(BigDecimal.ZERO, BigDecimal::add);
        if (totalDebit.compareTo(totalCredit) != 0) {
            throw new BusinessRuleException(
                    "Journal entry does not balance: debits " + totalDebit + " vs credits " + totalCredit
                            + " (difference " + totalDebit.subtract(totalCredit).abs() + ")");
        }

        JournalEntry entry = JournalEntry.builder()
                .entryDate(entryDate)
                .description(description)
                .reference(reference)
                .sourceType(sourceType)
                .sourceId(sourceId)
                .reversesEntry(reverses)
                .createdBy(currentUser())
                .build();
        for (JournalEntryLine line : lines) {
            line.setJournalEntry(entry);
            entry.getLines().add(line);
        }

        return journalEntryRepository.save(entry);
    }

    private User currentUser() {
        var auth = SecurityContextHolder.getContext().getAuthentication();
        if (auth == null) return null;
        return userRepository.findByEmail(auth.getName()).orElse(null);
    }

    private JournalEntry findOrThrow(Long id) {
        return journalEntryRepository.findById(id)
                .orElseThrow(() -> new ResourceNotFoundException("Journal entry not found with id: " + id));
    }

    private JournalEntryDto toDto(JournalEntry entry) {
        Long reversedById = journalEntryRepository.findByReversesEntryId(entry.getId()).map(JournalEntry::getId).orElse(null);
        List<JournalEntryLineDto> lineDtos = entry.getLines().stream()
                .map(l -> new JournalEntryLineDto(
                        l.getId(), l.getAccount().getId(), l.getAccount().getCode(), l.getAccount().getName(),
                        l.getDebitAmount(), l.getCreditAmount()
                ))
                .toList();
        BigDecimal totalDebit = lineDtos.stream().map(JournalEntryLineDto::debitAmount).reduce(BigDecimal.ZERO, BigDecimal::add);
        BigDecimal totalCredit = lineDtos.stream().map(JournalEntryLineDto::creditAmount).reduce(BigDecimal.ZERO, BigDecimal::add);

        return new JournalEntryDto(
                entry.getId(), entry.getEntryDate(), entry.getDescription(), entry.getReference(),
                entry.getSourceType(), entry.getSourceId(), lineDtos, totalDebit, totalCredit,
                entry.getCreatedBy() != null ? entry.getCreatedBy().getFullName() : null,
                entry.getCreatedAt(),
                entry.getReversesEntry() != null ? entry.getReversesEntry().getId() : null,
                reversedById,
                REVERSIBLE.contains(entry.getSourceType()) && reversedById == null && !ownedByExpense(entry)
        );
    }
}

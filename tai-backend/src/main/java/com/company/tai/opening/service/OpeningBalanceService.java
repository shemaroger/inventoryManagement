package com.company.tai.opening.service;

import com.company.tai.accounting.entity.JournalEntry;
import com.company.tai.accounting.entity.JournalEntryLine;
import com.company.tai.accounting.entity.JournalSourceType;
import com.company.tai.accounting.repository.JournalEntryRepository;
import com.company.tai.accounting.service.AccountService;
import com.company.tai.accounting.service.JournalService;
import com.company.tai.common.exception.BusinessRuleException;
import com.company.tai.common.exception.ResourceNotFoundException;
import com.company.tai.company.entity.PaymentAccount;
import com.company.tai.company.repository.PaymentAccountRepository;
import com.company.tai.inventory.dto.StockAdjustmentRequest;
import com.company.tai.inventory.entity.AdjustmentType;
import com.company.tai.inventory.entity.Product;
import com.company.tai.inventory.entity.Warehouse;
import com.company.tai.inventory.repository.ProductRepository;
import com.company.tai.inventory.repository.StockItemRepository;
import com.company.tai.inventory.repository.WarehouseRepository;
import com.company.tai.inventory.service.StockService;
import com.company.tai.opening.dto.OpeningBalanceDto;
import com.company.tai.opening.dto.OpeningBalanceRequest;
import com.company.tai.opening.dto.OpeningStatusDto;
import com.company.tai.opening.entity.OpeningBalance;
import com.company.tai.opening.entity.OpeningBalanceLine;
import com.company.tai.opening.repository.OpeningBalanceRepository;
import com.company.tai.user.entity.User;
import com.company.tai.user.repository.UserRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.util.*;

import static com.company.tai.accounting.service.JournalService.credit;
import static com.company.tai.accounting.service.JournalService.debit;

/**
 * Starts the books: cash on hand, money in each bank account / mobile money number, and the
 * stock counted on the shelves, all on one date, balanced by the owner's capital
 * (Cash + Bank + Inventory / Owner's Equity). Stock is added to the warehouses at the same time.
 */
@Service
@RequiredArgsConstructor
public class OpeningBalanceService {

    private static final String POSTED = "POSTED";
    private static final String REFERENCE = "Opening balances";

    private final OpeningBalanceRepository repository;
    private final JournalService journalService;
    private final JournalEntryRepository journalEntryRepository;
    private final AccountService accountService;
    private final PaymentAccountRepository paymentAccountRepository;
    private final ProductRepository productRepository;
    private final WarehouseRepository warehouseRepository;
    private final StockItemRepository stockItemRepository;
    private final StockService stockService;
    private final UserRepository userRepository;

    @Transactional(readOnly = true)
    public OpeningStatusDto status() {
        Optional<OpeningBalance> posted = repository.findFirstByStatusOrderByIdDesc(POSTED);
        long others = otherEntries(posted.map(OpeningBalance::getJournalEntry).orElse(null));
        return new OpeningStatusDto(posted.isPresent(), posted.map(o -> toDto(o, others == 0)).orElse(null), others);
    }

    @Transactional
    public OpeningBalanceDto post(OpeningBalanceRequest req) {
        if (repository.findFirstByStatusOrderByIdDesc(POSTED).isPresent()) {
            throw new BusinessRuleException("Opening balances are already posted — undo them first to enter them again");
        }
        if (req.asOfDate().isAfter(LocalDate.now())) throw new BusinessRuleException("The opening date can't be in the future");

        OpeningBalance ob = OpeningBalance.builder().asOfDate(req.asOfDate()).notes(blank(req.notes())).createdBy(currentUser()).build();
        BigDecimal cash = money(req.cash());

        BigDecimal bankTotal = BigDecimal.ZERO;
        Set<Long> seenAccounts = new HashSet<>();
        for (OpeningBalanceRequest.Bank b : Optional.ofNullable(req.banks()).orElse(List.of())) {
            BigDecimal amount = money(b.amount());
            if (amount.signum() == 0) continue;
            PaymentAccount account = null;
            if (b.paymentAccountId() != null) {
                if (!seenAccounts.add(b.paymentAccountId())) throw new BusinessRuleException("Each bank account or number can only be entered once");
                account = paymentAccountRepository.findById(b.paymentAccountId())
                        .orElseThrow(() -> new ResourceNotFoundException("Account not found with id: " + b.paymentAccountId()));
            }
            ob.getLines().add(OpeningBalanceLine.builder().openingBalance(ob).kind("BANK").paymentAccount(account).amount(amount).build());
            bankTotal = bankTotal.add(amount);
        }

        BigDecimal stockTotal = BigDecimal.ZERO;
        Set<String> seenStock = new HashSet<>();
        List<OpeningBalanceLine> stockLines = new ArrayList<>();
        for (OpeningBalanceRequest.Stock s : Optional.ofNullable(req.stock()).orElse(List.of())) {
            if (!seenStock.add(s.productId() + ":" + s.warehouseId())) {
                throw new BusinessRuleException("A product is entered twice for the same warehouse");
            }
            Product product = productRepository.findById(s.productId())
                    .orElseThrow(() -> new ResourceNotFoundException("Product not found with id: " + s.productId()));
            Warehouse warehouse = warehouseRepository.findById(s.warehouseId())
                    .orElseThrow(() -> new ResourceNotFoundException("Warehouse not found with id: " + s.warehouseId()));
            BigDecimal already = stockItemRepository.findByProductIdAndWarehouseId(product.getId(), warehouse.getId())
                    .map(i -> i.getQuantity()).orElse(BigDecimal.ZERO);
            if (already.signum() != 0) {
                throw new BusinessRuleException(product.getName() + " already has " + already.stripTrailingZeros().toPlainString() + " in "
                        + warehouse.getName() + " — opening stock is only for what isn't in the system yet");
            }
            BigDecimal unitCost = money(s.unitCost() != null ? s.unitCost() : product.getCostPrice());
            BigDecimal amount = s.quantity().multiply(unitCost).setScale(2, RoundingMode.HALF_UP);
            OpeningBalanceLine line = OpeningBalanceLine.builder().openingBalance(ob).kind("STOCK").product(product).warehouse(warehouse)
                    .quantity(s.quantity()).unitCost(unitCost).amount(amount).build();
            ob.getLines().add(line);
            stockLines.add(line);
            stockTotal = stockTotal.add(amount);
        }

        BigDecimal capital = cash.add(bankTotal).add(stockTotal);
        if (capital.signum() == 0) throw new BusinessRuleException("Enter at least the cash, a bank balance or some stock");
        ob.setCash(cash);
        ob.setBankTotal(bankTotal);
        ob.setStockTotal(stockTotal);
        ob.setCapital(capital);

        // Stock in, at its cost (the product's cost price becomes the average of what's now on hand).
        for (OpeningBalanceLine l : stockLines) {
            setAverageCost(l.getProduct(), l.getQuantity(), l.getUnitCost());
            stockService.applyAdjustmentWithoutLedgerPosting(new StockAdjustmentRequest(
                    l.getProduct().getId(), l.getWarehouse().getId(), AdjustmentType.INCREASE, l.getQuantity(), "Opening stock"));
        }

        List<JournalEntryLine> lines = new ArrayList<>();
        if (cash.signum() > 0) lines.add(debit(accountService.findByCode("1000"), cash));
        if (bankTotal.signum() > 0) lines.add(debit(accountService.findByCode("1010"), bankTotal));
        if (stockTotal.signum() > 0) lines.add(debit(accountService.findByCode("1200"), stockTotal));
        lines.add(credit(accountService.findByCode("3000"), capital));
        ob = repository.save(ob);
        ob.setJournalEntry(journalService.postEntry(req.asOfDate(), "Opening balances", REFERENCE,
                JournalSourceType.MANUAL, null, lines));
        return toDto(ob, true);
    }

    // Takes the opening balances back out (entry reversed, stock removed) so they can be entered
    // again — only while nothing else has been posted, so nothing can depend on them yet.
    @Transactional
    public void undo() {
        OpeningBalance ob = repository.findFirstByStatusOrderByIdDesc(POSTED)
                .orElseThrow(() -> new BusinessRuleException("No opening balances are posted"));
        if (otherEntries(ob.getJournalEntry()) > 0) {
            throw new BusinessRuleException("Other transactions have been posted since — correct the opening balances with a journal entry instead");
        }
        for (OpeningBalanceLine l : ob.getLines()) {
            if (!"STOCK".equals(l.getKind())) continue;
            stockService.applyAdjustmentWithoutLedgerPosting(new StockAdjustmentRequest(
                    l.getProduct().getId(), l.getWarehouse().getId(), AdjustmentType.DECREASE, l.getQuantity(), "Opening stock undone"));
        }
        journalService.reverseOwnedEntry(ob.getJournalEntry(), "opening balances undone");
        ob.setStatus("UNDONE");
    }

    // Journal entries other than opening balances (and their reversals when undone).
    private long otherEntries(JournalEntry ignored) {
        return journalEntryRepository.count() - journalEntryRepository.countByReferenceIn(List.of(REFERENCE, "Void of " + REFERENCE));
    }

    private void setAverageCost(Product product, BigDecimal quantity, BigDecimal unitCost) {
        BigDecimal onHand = stockItemRepository.findByProductId(product.getId()).stream()
                .map(s -> s.getQuantity()).reduce(BigDecimal.ZERO, BigDecimal::add);
        BigDecimal current = product.getCostPrice() == null ? BigDecimal.ZERO : product.getCostPrice();
        product.setCostPrice(onHand.signum() <= 0 ? unitCost
                : onHand.multiply(current).add(quantity.multiply(unitCost)).divide(onHand.add(quantity), 2, RoundingMode.HALF_UP));
    }

    private OpeningBalanceDto toDto(OpeningBalance o, boolean canUndo) {
        List<OpeningBalanceDto.Line> lines = o.getLines().stream().map(l -> "BANK".equals(l.getKind())
                ? new OpeningBalanceDto.Line("BANK", l.getPaymentAccount() != null ? l.getPaymentAccount().label() : "Other bank account", null, null, l.getAmount())
                : new OpeningBalanceDto.Line("STOCK", l.getProduct().getName() + " — " + l.getWarehouse().getName(), l.getQuantity(), l.getUnitCost(), l.getAmount())).toList();
        return new OpeningBalanceDto(o.getId(), o.getAsOfDate(), o.getCash(), o.getBankTotal(), o.getStockTotal(), o.getCapital(),
                o.getJournalEntry() != null ? o.getJournalEntry().getId() : null, o.getNotes(),
                o.getCreatedBy() != null ? o.getCreatedBy().getFullName() : null, o.getCreatedAt(), canUndo, lines);
    }

    private static BigDecimal money(BigDecimal v) {
        return (v == null ? BigDecimal.ZERO : v).setScale(2, RoundingMode.HALF_UP);
    }

    private static String blank(String s) {
        return s == null || s.isBlank() ? null : s.trim();
    }

    private User currentUser() {
        var auth = SecurityContextHolder.getContext().getAuthentication();
        return auth == null ? null : userRepository.findByEmail(auth.getName()).orElse(null);
    }
}

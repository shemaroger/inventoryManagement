package com.company.tai.expense.service;

import com.company.tai.accounting.entity.Account;
import com.company.tai.accounting.entity.AccountType;
import com.company.tai.accounting.entity.JournalEntry;
import com.company.tai.accounting.service.AccountService;
import com.company.tai.accounting.service.JournalService;
import com.company.tai.common.exception.BusinessRuleException;
import com.company.tai.common.exception.ResourceNotFoundException;
import com.company.tai.common.sequence.DocumentNumberService;
import com.company.tai.company.service.PaymentAccountService;
import com.company.tai.expense.dto.*;
import com.company.tai.expense.entity.Expense;
import com.company.tai.expense.entity.ExpenseStatus;
import com.company.tai.expense.entity.RecurringExpense;
import com.company.tai.expense.repository.ExpenseRepository;
import com.company.tai.sales.entity.SalePaymentMethod;
import com.company.tai.user.entity.User;
import com.company.tai.user.repository.UserRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;

@Service
@RequiredArgsConstructor
public class ExpenseService {

    public static final String SEQUENCE = "EXPENSE";
    // Posted automatically (sales, stock adjustments, depreciation, asset disposals) — never recorded by hand as an expense.
    private static final Set<String> SYSTEM_EXPENSE_ACCOUNTS = Set.of("5000", "5200", "5210", "5500", "5510");

    private final ExpenseRepository expenseRepository;
    private final AccountService accountService;
    private final JournalService journalService;
    private final PaymentAccountService paymentAccountService;
    private final DocumentNumberService documentNumberService;
    private final UserRepository userRepository;

    @Transactional(readOnly = true)
    public List<ExpenseCategoryDto> categories() {
        return accountService.listByType(AccountType.EXPENSE).stream()
                .filter(a -> !SYSTEM_EXPENSE_ACCOUNTS.contains(a.getCode()))
                .map(a -> new ExpenseCategoryDto(a.getId(), a.getCode(), a.getName()))
                .toList();
    }

    @Transactional(readOnly = true)
    public Page<ExpenseDto> search(LocalDate from, LocalDate to, Long categoryId, SalePaymentMethod method,
                                   ExpenseStatus status, String q, Pageable pageable) {
        // Only the filters actually given go into the query.
        List<Specification<Expense>> filters = new ArrayList<>();
        if (from != null) filters.add((e, cq, cb) -> cb.greaterThanOrEqualTo(e.get("expenseDate"), from));
        if (to != null) filters.add((e, cq, cb) -> cb.lessThanOrEqualTo(e.get("expenseDate"), to));
        if (categoryId != null) filters.add((e, cq, cb) -> cb.equal(e.get("category").get("id"), categoryId));
        if (method != null) filters.add((e, cq, cb) -> cb.equal(e.get("paidMethod"), method));
        if (status != null) filters.add((e, cq, cb) -> cb.equal(e.get("status"), status));
        if (q != null && !q.isBlank()) {
            String like = "%" + q.trim().toLowerCase() + "%";
            filters.add((e, cq, cb) -> cb.or(
                    cb.like(cb.lower(e.get("description")), like),
                    cb.like(cb.lower(cb.coalesce(e.get("payee"), "")), like),
                    cb.like(cb.lower(cb.coalesce(e.get("reference"), "")), like),
                    cb.like(cb.lower(e.get("expenseNumber")), like)));
        }
        Pageable sorted = PageRequest.of(pageable.getPageNumber(), pageable.getPageSize(),
                Sort.by(Sort.Order.desc("expenseDate"), Sort.Order.desc("id")));
        return expenseRepository.findAll(Specification.allOf(filters), sorted).map(ExpenseService::toDto);
    }

    @Transactional(readOnly = true)
    public ExpenseDto getById(Long id) {
        return toDto(findOrThrow(id));
    }

    @Transactional(readOnly = true)
    public ExpenseSummaryDto summary(LocalDate from, LocalDate to) {
        List<ExpenseSummaryDto.CategoryTotal> rows = expenseRepository.totalsByCategory(from, to).stream()
                .map(r -> new ExpenseSummaryDto.CategoryTotal((Long) r[0], (String) r[1], (String) r[2],
                        (BigDecimal) r[3], ((Number) r[4]).longValue()))
                .toList();
        BigDecimal total = rows.stream().map(ExpenseSummaryDto.CategoryTotal::total).reduce(BigDecimal.ZERO, BigDecimal::add);
        long count = rows.stream().mapToLong(ExpenseSummaryDto.CategoryTotal::count).sum();
        return new ExpenseSummaryDto(from, to, total, count, rows);
    }

    @Transactional
    public ExpenseDto create(CreateExpenseRequest request) {
        return toDto(record(request, null, null));
    }

    // An EXPENSE account that can be chosen as a category.
    public Account expenseCategory(Long categoryId) {
        Account category = accountService.findOrThrow(categoryId);
        if (category.getAccountType() != AccountType.EXPENSE) {
            throw new BusinessRuleException("Account " + category.getCode() + " (" + category.getName() + ") is not an expense category");
        }
        if (!category.isActive()) {
            throw new BusinessRuleException("Account " + category.getCode() + " (" + category.getName()
                    + ") is inactive and cannot be posted to");
        }
        if (SYSTEM_EXPENSE_ACCOUNTS.contains(category.getCode())) {
            throw new BusinessRuleException(category.getName() + " is posted automatically — choose another category");
        }
        return category;
    }

    // Records an expense and posts its journal entry. `recurring`/`dueDate` link it to the
    // occurrence of a regular expense it pays.
    @Transactional
    public Expense record(CreateExpenseRequest request, RecurringExpense recurring, LocalDate dueDate) {
        if (request.expenseDate().isAfter(LocalDate.now())) {
            throw new BusinessRuleException("An expense can't be dated in the future");
        }
        Account category = expenseCategory(request.categoryId());
        BigDecimal amount = request.amount().setScale(2, RoundingMode.HALF_UP);
        BigDecimal vat = request.vatAmount() == null ? BigDecimal.ZERO : request.vatAmount().setScale(2, RoundingMode.HALF_UP);
        if (vat.compareTo(amount) >= 0) {
            throw new BusinessRuleException("The VAT (" + vat + ") must be less than the amount paid (" + amount + ")");
        }
        journalService.assertPeriodOpen(request.expenseDate());

        Expense expense = expenseRepository.save(Expense.builder()
                .expenseNumber(documentNumberService.next(SEQUENCE, "EXP-"))
                .expenseDate(request.expenseDate())
                .category(category)
                .description(request.description().trim())
                .payee(blankToNull(request.payee()))
                .reference(blankToNull(request.reference()))
                .amount(amount)
                .vatAmount(vat)
                .paidMethod(request.paidMethod())
                // The same company numbers/accounts that money is received into.
                .paidAccount(paymentAccountService.resolvePaying(request.paidMethod(), request.paidAccountId()))
                .notes(blankToNull(request.notes()))
                .recurringExpense(recurring)
                .dueDate(dueDate)
                .createdBy(currentUser())
                .build());

        String description = expense.getDescription() + (expense.getPayee() != null ? " — " + expense.getPayee() : "");
        JournalEntry entry = journalService.postExpenseEntry(expense.getExpenseDate(), description, expense.getExpenseNumber(),
                expense.getId(), category, amount, vat, request.paidMethod() == SalePaymentMethod.CASH);
        expense.setJournalEntry(entry);
        return expense;
    }

    // Undoes a wrong expense: its journal entry is reversed (dated today) and it stays on record.
    @Transactional
    public ExpenseDto voidExpense(Long id, VoidExpenseRequest request) {
        Expense expense = expenseRepository.findByIdForUpdate(id)
                .orElseThrow(() -> new ResourceNotFoundException("Expense not found with id: " + id));
        if (expense.getStatus() == ExpenseStatus.VOIDED) {
            throw new BusinessRuleException(expense.getExpenseNumber() + " is already voided");
        }
        if (expense.getJournalEntry() != null) {
            journalService.reverseExpenseEntry(expense.getJournalEntry(), request.reason());
        }
        expense.setStatus(ExpenseStatus.VOIDED);
        expense.setVoidReason(request.reason().trim());
        expense.setVoidedAt(Instant.now());
        expense.setVoidedBy(currentUser());
        return toDto(expense);
    }

    private Expense findOrThrow(Long id) {
        return expenseRepository.findById(id).orElseThrow(() -> new ResourceNotFoundException("Expense not found with id: " + id));
    }

    private User currentUser() {
        var auth = SecurityContextHolder.getContext().getAuthentication();
        return auth == null ? null : userRepository.findByEmail(auth.getName()).orElse(null);
    }

    private static String blankToNull(String s) {
        return s == null || s.isBlank() ? null : s.trim();
    }

    public static ExpenseDto toDto(Expense e) {
        return new ExpenseDto(
                e.getId(), e.getExpenseNumber(), e.getExpenseDate(),
                e.getCategory().getId(), e.getCategory().getCode(), e.getCategory().getName(),
                e.getDescription(), e.getPayee(), e.getReference(),
                e.getAmount(), e.getVatAmount(), e.getAmount().subtract(e.getVatAmount()),
                e.getPaidMethod(),
                e.getPaidAccount() != null ? e.getPaidAccount().getId() : null,
                e.getPaidAccount() != null ? e.getPaidAccount().label() : null,
                e.getNotes(),
                e.getJournalEntry() != null ? e.getJournalEntry().getId() : null,
                e.getRecurringExpense() != null ? e.getRecurringExpense().getId() : null,
                e.getDueDate(),
                e.getStatus(), e.getVoidReason(), e.getVoidedAt(),
                e.getVoidedBy() != null ? e.getVoidedBy().getFullName() : null,
                e.getCreatedBy() != null ? e.getCreatedBy().getFullName() : null,
                e.getCreatedAt()
        );
    }
}

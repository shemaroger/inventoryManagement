package com.company.tai.expense.entity;

import com.company.tai.accounting.entity.Account;
import com.company.tai.accounting.entity.JournalEntry;
import com.company.tai.company.entity.PaymentAccount;
import com.company.tai.sales.entity.SalePaymentMethod;
import com.company.tai.user.entity.User;
import jakarta.persistence.*;
import lombok.*;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;

// Money the business spent: rent, salaries, fuel, a bill… Each one posts a journal entry
// (expense category up, input VAT up if reclaimed, Cash or Bank down).
@Entity
@Table(name = "expenses")
@Getter @Setter @NoArgsConstructor @AllArgsConstructor @Builder
public class Expense {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "expense_number", nullable = false, unique = true, length = 30)
    private String expenseNumber;

    @Column(name = "expense_date", nullable = false)
    private LocalDate expenseDate;

    // An EXPENSE account from the chart of accounts, e.g. 5330 Fuel and transport.
    @ManyToOne(optional = false)
    @JoinColumn(name = "category_account_id")
    private Account category;

    @Column(nullable = false)
    private String description;

    // Who was paid: a landlord, an employee, a fuel station…
    private String payee;

    // The receipt or invoice number.
    private String reference;

    // Total paid, VAT included.
    @Column(nullable = false)
    private BigDecimal amount;

    // The part of the amount reclaimed as input VAT (only with a VAT invoice).
    @Column(name = "vat_amount", nullable = false)
    @Builder.Default
    private BigDecimal vatAmount = BigDecimal.ZERO;

    @Enumerated(EnumType.STRING)
    @Column(name = "paid_method", nullable = false, length = 20)
    private SalePaymentMethod paidMethod;

    // The company mobile money number or bank account the money left from (none for cash).
    @ManyToOne
    @JoinColumn(name = "paid_account_id")
    private PaymentAccount paidAccount;

    private String notes;

    // Set when this pays one occurrence of a regular expense.
    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "recurring_expense_id")
    private RecurringExpense recurringExpense;

    @Column(name = "due_date")
    private LocalDate dueDate;

    @OneToOne
    @JoinColumn(name = "journal_entry_id")
    private JournalEntry journalEntry;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    @Builder.Default
    private ExpenseStatus status = ExpenseStatus.RECORDED;

    @Column(name = "void_reason")
    private String voidReason;

    @Column(name = "voided_at")
    private Instant voidedAt;

    @ManyToOne
    @JoinColumn(name = "voided_by")
    private User voidedBy;

    @ManyToOne
    @JoinColumn(name = "created_by")
    private User createdBy;

    @Column(name = "created_at")
    private Instant createdAt;

    @PrePersist
    void onCreate() {
        createdAt = Instant.now();
    }
}

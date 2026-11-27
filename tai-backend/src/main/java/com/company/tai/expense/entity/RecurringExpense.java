package com.company.tai.expense.entity;

import com.company.tai.accounting.entity.Account;
import com.company.tai.company.entity.PaymentAccount;
import com.company.tai.sales.entity.SalePaymentMethod;
import com.company.tai.user.entity.User;
import jakarta.persistence.*;
import lombok.*;

import java.math.BigDecimal;
import java.time.DayOfWeek;
import java.time.Instant;
import java.time.LocalDate;
import java.util.Arrays;
import java.util.Set;
import java.util.stream.Collectors;

// An expense that repeats (rent every month, casual wages every working day…). Each occurrence
// is recorded as an ordinary Expense, with the amount adjustable, or skipped.
@Entity
@Table(name = "recurring_expenses")
@Getter @Setter @NoArgsConstructor @AllArgsConstructor @Builder
public class RecurringExpense {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false)
    private String name;

    @ManyToOne(optional = false)
    @JoinColumn(name = "category_account_id")
    private Account category;

    private String payee;

    // The usual amount, VAT included.
    @Column(nullable = false)
    private BigDecimal amount;

    // The amount changes each time (e.g. electricity): the last amount paid is suggested.
    @Column(name = "variable_amount", nullable = false)
    private boolean variableAmount;

    // Paid against a VAT invoice: 18% of each payment is reclaimed.
    @Column(name = "has_vat", nullable = false)
    private boolean hasVat;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private RecurringFrequency frequency;

    // DAILY only: "1,2,3,4,5,6" (Monday = 1 … Sunday = 7).
    private String weekdays;

    @Column(name = "start_date", nullable = false)
    private LocalDate startDate;

    @Column(name = "end_date")
    private LocalDate endDate;

    @Enumerated(EnumType.STRING)
    @Column(name = "paid_method", nullable = false, length = 20)
    private SalePaymentMethod paidMethod;

    @ManyToOne
    @JoinColumn(name = "paid_account_id")
    private PaymentAccount paidAccount;

    private String notes;

    @Column(nullable = false)
    @Builder.Default
    private boolean active = true;

    @ManyToOne
    @JoinColumn(name = "created_by")
    private User createdBy;

    @Column(name = "created_at")
    private Instant createdAt;

    @Column(name = "updated_at")
    private Instant updatedAt;

    @PrePersist
    void onCreate() {
        createdAt = Instant.now();
        updatedAt = createdAt;
    }

    @PreUpdate
    void onUpdate() {
        updatedAt = Instant.now();
    }

    public Set<DayOfWeek> weekdaySet() {
        if (weekdays == null || weekdays.isBlank()) return Set.of(DayOfWeek.values());
        return Arrays.stream(weekdays.split(",")).map(String::trim).filter(s -> !s.isEmpty())
                .map(s -> DayOfWeek.of(Integer.parseInt(s))).collect(Collectors.toSet());
    }

    // Whether a payment falls due on this date. A monthly one started on the 31st falls on the
    // last day of shorter months.
    public boolean occursOn(LocalDate d) {
        if (d.isBefore(startDate) || (endDate != null && d.isAfter(endDate))) return false;
        return switch (frequency) {
            case DAILY -> weekdaySet().contains(d.getDayOfWeek());
            case WEEKLY -> d.getDayOfWeek() == startDate.getDayOfWeek();
            case MONTHLY -> d.getDayOfMonth() == Math.min(startDate.getDayOfMonth(), d.lengthOfMonth());
            case YEARLY -> d.getMonth() == startDate.getMonth()
                    && d.getDayOfMonth() == Math.min(startDate.getDayOfMonth(), d.lengthOfMonth());
        };
    }
}

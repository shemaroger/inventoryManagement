package com.company.tai.expense.entity;

import com.company.tai.user.entity.User;
import jakarta.persistence.*;
import lombok.*;

import java.time.Instant;
import java.time.LocalDate;

// An occurrence deliberately not paid (e.g. no casual workers that day).
@Entity
@Table(name = "recurring_expense_skips")
@Getter @Setter @NoArgsConstructor @AllArgsConstructor @Builder
public class RecurringExpenseSkip {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(optional = false)
    @JoinColumn(name = "recurring_expense_id")
    private RecurringExpense recurringExpense;

    @Column(name = "due_date", nullable = false)
    private LocalDate dueDate;

    private String reason;

    @ManyToOne
    @JoinColumn(name = "skipped_by")
    private User skippedBy;

    @Column(name = "skipped_at")
    private Instant skippedAt;

    @PrePersist
    void onCreate() {
        skippedAt = Instant.now();
    }
}

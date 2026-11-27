package com.company.tai.opening.entity;

import com.company.tai.accounting.entity.JournalEntry;
import com.company.tai.user.entity.User;
import jakarta.persistence.*;
import lombok.*;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;

// What the business had the day it started using TAI: cash, money in each bank account or
// mobile money number, and stock. Posted as one entry against the owner's capital.
@Entity
@Table(name = "opening_balances")
@Getter @Setter @NoArgsConstructor @AllArgsConstructor @Builder
public class OpeningBalance {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "as_of_date", nullable = false)
    private LocalDate asOfDate;

    @Column(nullable = false)
    private BigDecimal cash;

    @Column(name = "bank_total", nullable = false)
    private BigDecimal bankTotal;

    @Column(name = "stock_total", nullable = false)
    private BigDecimal stockTotal;

    @Column(nullable = false)
    private BigDecimal capital;

    @OneToOne
    @JoinColumn(name = "journal_entry_id")
    private JournalEntry journalEntry;

    private String notes;

    // POSTED or UNDONE
    @Column(nullable = false, length = 20)
    @Builder.Default
    private String status = "POSTED";

    @ManyToOne
    @JoinColumn(name = "created_by")
    private User createdBy;

    @Column(name = "created_at", nullable = false)
    @Builder.Default
    private Instant createdAt = Instant.now();

    @OneToMany(mappedBy = "openingBalance", cascade = CascadeType.ALL, orphanRemoval = true)
    @Builder.Default
    private List<OpeningBalanceLine> lines = new ArrayList<>();
}

package com.company.tai.returns.entity;

import com.company.tai.sales.entity.Sale;
import com.company.tai.user.entity.User;
import jakarta.persistence.*;
import lombok.*;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;

// A customer return against a COMPLETED sale — the credit note (CN-xxxxxx) for goods brought back.
@Entity
@Table(name = "sales_returns")
@Getter @Setter @NoArgsConstructor @AllArgsConstructor @Builder
public class SalesReturn {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "return_number", nullable = false, unique = true, length = 30)
    private String returnNumber;

    @ManyToOne(optional = false)
    @JoinColumn(name = "sale_id")
    private Sale sale;

    @Column(name = "return_date", nullable = false)
    private LocalDate returnDate;

    @Enumerated(EnumType.STRING)
    @Column(name = "refund_method", nullable = false)
    private RefundMethod refundMethod;

    @Column(nullable = false)
    private String reason;

    @OneToMany(mappedBy = "salesReturn", cascade = CascadeType.ALL, orphanRemoval = true)
    @Builder.Default
    private List<SalesReturnLine> lines = new ArrayList<>();

    @Column(nullable = false)
    private BigDecimal subtotal;

    @Column(name = "vat_amount", nullable = false)
    private BigDecimal vatAmount;

    @Column(name = "total_amount", nullable = false)
    private BigDecimal totalAmount;

    // How totalAmount was settled: credited against the customer's receivable, refunded as money
    // (via refundMethod), or — for a reversal of a part-paid CREDIT sale — both. Always sums to
    // totalAmount (DB CHECK constraint).
    @Column(name = "credited_amount", nullable = false)
    @Builder.Default
    private BigDecimal creditedAmount = BigDecimal.ZERO;

    @Column(name = "refunded_amount", nullable = false)
    @Builder.Default
    private BigDecimal refundedAmount = BigDecimal.ZERO;

    // True for the credit note that reversed the whole sale, false for an ordinary return.
    @Column(name = "is_reversal", nullable = false)
    @Builder.Default
    private boolean reversal = false;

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

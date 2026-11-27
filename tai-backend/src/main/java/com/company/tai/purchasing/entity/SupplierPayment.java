package com.company.tai.purchasing.entity;

import jakarta.persistence.*;
import lombok.*;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;

@Entity
@Table(name = "supplier_payments")
@Getter @Setter @NoArgsConstructor @AllArgsConstructor @Builder
public class SupplierPayment {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(optional = false)
    @JoinColumn(name = "supplier_id")
    private Supplier supplier;

    @ManyToOne
    @JoinColumn(name = "purchase_order_id")
    private PurchaseOrder purchaseOrder;

    @Column(nullable = false)
    private BigDecimal amount;

    @Column(name = "payment_date", nullable = false)
    @Builder.Default
    private LocalDate paymentDate = LocalDate.now();

    private String notes;

    // How it was paid (empty = cash): mobile money and bank transfers come out of Bank.
    @Enumerated(EnumType.STRING)
    @Column(name = "payment_method", length = 20)
    private com.company.tai.sales.entity.SalePaymentMethod paymentMethod;

    @ManyToOne
    @JoinColumn(name = "account_id")
    private com.company.tai.company.entity.PaymentAccount account;

    @Column(name = "created_at")
    private Instant createdAt;

    @PrePersist
    void onCreate() {
        createdAt = Instant.now();
    }
}

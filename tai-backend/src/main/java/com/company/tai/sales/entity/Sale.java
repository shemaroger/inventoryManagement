package com.company.tai.sales.entity;

import com.company.tai.inventory.entity.Warehouse;
import com.company.tai.user.entity.User;
import jakarta.persistence.*;
import lombok.*;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;

@Entity
@Table(name = "sales")
@Getter @Setter @NoArgsConstructor @AllArgsConstructor @Builder
public class Sale {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(optional = false)
    @JoinColumn(name = "customer_id")
    private Customer customer;

    @ManyToOne(optional = false)
    @JoinColumn(name = "warehouse_id")
    private Warehouse warehouse;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    @Builder.Default
    private SaleStatus status = SaleStatus.QUOTATION;

    @Enumerated(EnumType.STRING)
    @Column(name = "payment_type", nullable = false)
    @Builder.Default
    private PaymentType paymentType = PaymentType.CASH;

    @Column(name = "sale_date", nullable = false)
    @Builder.Default
    private LocalDate saleDate = LocalDate.now();

    @OneToMany(mappedBy = "sale", cascade = CascadeType.ALL, orphanRemoval = true)
    @Builder.Default
    private List<SaleLine> lines = new ArrayList<>();

    // How the money paid now is split across methods (see SalePaidWith). Empty for a plain
    // credit sale, and for cash sales recorded before split payments existed.
    @OneToMany(mappedBy = "sale", cascade = CascadeType.ALL, orphanRemoval = true)
    @OrderBy("id")
    @Builder.Default
    private List<SalePaidWith> paidWith = new ArrayList<>();

    private String notes;

    // Partial payment (CREDIT sales only): paid straight away, recorded as a SalePayment when the
    // sale is completed. Zero for a plain credit sale.
    // depositMethod is how the money paid at the time of sale arrives: the partial payment of a
    // CREDIT sale, or the full amount of a CASH sale (cash, mobile money or bank transfer — it
    // decides whether the sale is booked to Cash or Bank).
    @Column(name = "deposit_amount", nullable = false)
    @Builder.Default
    private BigDecimal depositAmount = BigDecimal.ZERO;

    @Enumerated(EnumType.STRING)
    @Column(name = "deposit_method", length = 20)
    private SalePaymentMethod depositMethod;

    // Which mobile money number or bank account received that money (none for cash).
    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "deposit_account_id")
    private com.company.tai.company.entity.PaymentAccount depositAccount;

    // Assigned once, when the sale is COMPLETED — quotations and confirmed sales have no invoice.
    @Column(name = "invoice_number", unique = true, length = 30)
    private String invoiceNumber;

    @Column(name = "invoice_date")
    private LocalDate invoiceDate;

    @ManyToOne
    @JoinColumn(name = "created_by")
    private User createdBy;

    // Set when someone with SALE_PRICE_APPROVE allowed prices below the minimum margin. Cleared
    // whenever the sale is edited, so an approval always covers the prices it was given for.
    @ManyToOne
    @JoinColumn(name = "price_approved_by")
    private User priceApprovedBy;

    @Column(name = "price_approved_at")
    private Instant priceApprovedAt;

    @Column(name = "price_approval_note")
    private String priceApprovalNote;

    @Column(name = "created_at")
    private Instant createdAt;

    @Column(name = "updated_at")
    private Instant updatedAt;

    @PrePersist
    void onCreate() {
        createdAt = Instant.now();
        updatedAt = Instant.now();
    }

    @PreUpdate
    void onUpdate() {
        updatedAt = Instant.now();
    }
}

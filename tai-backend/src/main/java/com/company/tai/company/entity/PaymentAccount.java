package com.company.tai.company.entity;

import com.company.tai.sales.entity.SalePaymentMethod;
import jakarta.persistence.*;
import lombok.*;

import java.time.Instant;

// A mobile money number or bank account the company receives money into. Accounts are
// deactivated rather than deleted, because past sales and payments point to them.
@Entity
@Table(name = "payment_accounts")
@Getter @Setter @NoArgsConstructor @AllArgsConstructor @Builder
public class PaymentAccount {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private SalePaymentMethod method;

    // e.g. "MTN MoMo", "Airtel Money", "Bank of Kigali"
    @Column(nullable = false, length = 100)
    private String provider;

    // The phone number for mobile money, the account number for a bank.
    @Column(name = "account_number", nullable = false, length = 50)
    private String accountNumber;

    @Column(name = "account_name", length = 150)
    private String accountName;

    @Column(nullable = false)
    @Builder.Default
    private boolean active = true;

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

    // How the account is shown on screens and documents: "MTN MoMo · 0788 123 456".
    public String label() {
        return provider + " · " + accountNumber;
    }
}

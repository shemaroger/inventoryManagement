package com.company.tai.sales.entity;

import com.company.tai.company.entity.PaymentAccount;
import jakarta.persistence.*;
import lombok.*;

import java.math.BigDecimal;

// One part of the money paid at the time of sale: e.g. 50,000 by MTN MoMo and 18,000 in cash.
@Entity
@Table(name = "sale_paid_with")
@Getter @Setter @NoArgsConstructor @AllArgsConstructor @Builder
public class SalePaidWith {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(optional = false, fetch = FetchType.LAZY)
    @JoinColumn(name = "sale_id")
    private Sale sale;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private SalePaymentMethod method;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "account_id")
    private PaymentAccount account;

    @Column(nullable = false)
    private BigDecimal amount;
}

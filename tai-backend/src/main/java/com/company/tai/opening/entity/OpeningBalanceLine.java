package com.company.tai.opening.entity;

import com.company.tai.company.entity.PaymentAccount;
import com.company.tai.inventory.entity.Product;
import com.company.tai.inventory.entity.Warehouse;
import jakarta.persistence.*;
import lombok.*;

import java.math.BigDecimal;

@Entity
@Table(name = "opening_balance_lines")
@Getter @Setter @NoArgsConstructor @AllArgsConstructor @Builder
public class OpeningBalanceLine {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(optional = false)
    @JoinColumn(name = "opening_balance_id")
    private OpeningBalance openingBalance;

    // BANK or STOCK
    @Column(nullable = false, length = 10)
    private String kind;

    @ManyToOne
    @JoinColumn(name = "payment_account_id")
    private PaymentAccount paymentAccount;

    @ManyToOne
    @JoinColumn(name = "product_id")
    private Product product;

    @ManyToOne
    @JoinColumn(name = "warehouse_id")
    private Warehouse warehouse;

    private BigDecimal quantity;

    @Column(name = "unit_cost")
    private BigDecimal unitCost;

    @Column(nullable = false)
    private BigDecimal amount;
}

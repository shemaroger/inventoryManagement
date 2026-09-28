package com.company.tai.returns.entity;

import com.company.tai.inventory.entity.Product;
import com.company.tai.sales.entity.SaleLine;
import jakarta.persistence.*;
import lombok.*;

import java.math.BigDecimal;

@Entity
@Table(name = "sales_return_lines")
@Getter @Setter @NoArgsConstructor @AllArgsConstructor @Builder
public class SalesReturnLine {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(optional = false)
    @JoinColumn(name = "sales_return_id")
    private SalesReturn salesReturn;

    @ManyToOne(optional = false)
    @JoinColumn(name = "sale_line_id")
    private SaleLine saleLine;

    @ManyToOne(optional = false)
    @JoinColumn(name = "product_id")
    private Product product;

    @Column(nullable = false)
    private BigDecimal quantity;

    // Copied from the sale line at return time, so the credit note refunds exactly what was charged.
    @Column(name = "unit_price", nullable = false)
    private BigDecimal unitPrice;

    @Column(name = "discount_percent", nullable = false)
    private BigDecimal discountPercent;

    @Column(name = "line_total", nullable = false)
    private BigDecimal lineTotal;

    @Enumerated(EnumType.STRING)
    @Column(name = "item_condition", nullable = false)
    private ReturnedItemCondition condition;
}

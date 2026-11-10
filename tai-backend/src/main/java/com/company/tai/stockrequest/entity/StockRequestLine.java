package com.company.tai.stockrequest.entity;

import com.company.tai.inventory.entity.Product;
import com.company.tai.reorder.entity.ReorderSuggestion;
import jakarta.persistence.*;
import lombok.*;

import java.math.BigDecimal;

@Entity
@Table(name = "stock_request_lines")
@Getter @Setter @NoArgsConstructor @AllArgsConstructor @Builder
public class StockRequestLine {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(optional = false)
    @JoinColumn(name = "stock_request_id")
    private StockRequest stockRequest;

    @ManyToOne(optional = false)
    @JoinColumn(name = "product_id")
    private Product product;

    @Column(name = "requested_quantity", nullable = false)
    private BigDecimal requestedQuantity;

    @Column(name = "approved_quantity")
    private BigDecimal approvedQuantity;

    // The open reorder suggestion this line answers, if any — closed out (ORDERED/DISMISSED)
    // when the request is ordered or rejected.
    @ManyToOne
    @JoinColumn(name = "reorder_suggestion_id")
    private ReorderSuggestion reorderSuggestion;
}

package com.company.tai.inventory.entity;

import jakarta.persistence.*;
import lombok.*;

@Entity
@Table(name = "categories")
@Getter @Setter @NoArgsConstructor @AllArgsConstructor @Builder
public class Category {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false, unique = true)
    private String name;

    @ManyToOne
    @JoinColumn(name = "parent_id")
    private Category parent;

    // Lowest margin (%) a sale of this category may make without approval; null = company default.
    @Column(name = "min_margin_percent")
    private java.math.BigDecimal minMarginPercent;
}

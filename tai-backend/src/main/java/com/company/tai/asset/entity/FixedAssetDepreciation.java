package com.company.tai.asset.entity;

import com.company.tai.accounting.entity.JournalEntry;
import jakarta.persistence.*;
import lombok.*;

import java.math.BigDecimal;
import java.time.LocalDate;

// Depreciation charged on one asset for one month (it may include catching up earlier months).
@Entity
@Table(name = "fixed_asset_depreciation")
@Getter @Setter @NoArgsConstructor @AllArgsConstructor @Builder
public class FixedAssetDepreciation {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(optional = false)
    @JoinColumn(name = "asset_id")
    private FixedAsset asset;

    // First day of the month.
    @Column(nullable = false)
    private LocalDate period;

    @Column(nullable = false)
    private BigDecimal amount;

    @ManyToOne
    @JoinColumn(name = "journal_entry_id")
    private JournalEntry journalEntry;
}

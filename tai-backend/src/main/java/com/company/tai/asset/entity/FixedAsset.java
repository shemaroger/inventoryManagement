package com.company.tai.asset.entity;

import com.company.tai.accounting.entity.JournalEntry;
import com.company.tai.company.entity.PaymentAccount;
import com.company.tai.sales.entity.SalePaymentMethod;
import com.company.tai.user.entity.User;
import jakarta.persistence.*;
import lombok.*;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Instant;
import java.time.LocalDate;
import java.time.YearMonth;
import java.time.temporal.ChronoUnit;

@Entity
@Table(name = "fixed_assets")
@Getter @Setter @NoArgsConstructor @AllArgsConstructor @Builder
public class FixedAsset {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "asset_number", nullable = false, unique = true, length = 30)
    private String assetNumber;

    @Column(nullable = false)
    private String name;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 30)
    private AssetCategory category;

    @Column(name = "serial_number")
    private String serialNumber;

    private String location;

    @Column(name = "assigned_to")
    private String assignedTo;

    private String supplier;

    @Column(name = "invoice_reference")
    private String invoiceReference;

    @Column(name = "acquisition_date", nullable = false)
    private LocalDate acquisitionDate;

    @Column(name = "amount_paid", nullable = false)
    private BigDecimal amountPaid;

    @Column(name = "vat_amount", nullable = false)
    @Builder.Default
    private BigDecimal vatAmount = BigDecimal.ZERO;

    @Column(name = "useful_life_months")
    private Integer usefulLifeMonths;

    @Column(name = "residual_value", nullable = false)
    @Builder.Default
    private BigDecimal residualValue = BigDecimal.ZERO;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private AssetFunding funding;

    @Enumerated(EnumType.STRING)
    @Column(name = "paid_method", length = 20)
    private SalePaymentMethod paidMethod;

    @ManyToOne
    @JoinColumn(name = "paid_account_id")
    private PaymentAccount paidAccount;

    @Column(name = "opening_depreciation", nullable = false)
    @Builder.Default
    private BigDecimal openingDepreciation = BigDecimal.ZERO;

    // Accumulated depreciation at depreciation_start (see V33).
    @Column(name = "depreciation_base", nullable = false)
    @Builder.Default
    private BigDecimal depreciationBase = BigDecimal.ZERO;

    @Column(name = "depreciation_start", nullable = false)
    private LocalDate depreciationStart;

    @Column(name = "depreciation_months")
    private Integer depreciationMonths;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    @Builder.Default
    private AssetStatus status = AssetStatus.IN_USE;

    @OneToOne
    @JoinColumn(name = "acquisition_entry_id")
    private JournalEntry acquisitionEntry;

    @Column(name = "disposal_date")
    private LocalDate disposalDate;

    @Column(name = "disposal_proceeds")
    private BigDecimal disposalProceeds;

    @Enumerated(EnumType.STRING)
    @Column(name = "disposal_method", length = 20)
    private SalePaymentMethod disposalMethod;

    @ManyToOne
    @JoinColumn(name = "disposal_account_id")
    private PaymentAccount disposalAccount;

    @Column(name = "disposal_reason")
    private String disposalReason;

    @OneToOne
    @JoinColumn(name = "disposal_entry_id")
    private JournalEntry disposalEntry;

    @Column(name = "void_reason")
    private String voidReason;

    private String notes;

    @ManyToOne
    @JoinColumn(name = "created_by")
    private User createdBy;

    @Column(name = "created_at")
    private Instant createdAt;

    @PrePersist
    void onCreate() {
        createdAt = Instant.now();
    }

    // What the asset is carried at: the price without the VAT reclaimed.
    public BigDecimal cost() {
        return amountPaid.subtract(vatAmount);
    }

    public BigDecimal depreciable() {
        return cost().subtract(residualValue).max(BigDecimal.ZERO);
    }

    public boolean depreciates() {
        return depreciationMonths != null && depreciable().signum() > 0;
    }

    // Straight line: what's left to depreciate after the base, spread evenly.
    public BigDecimal monthlyDepreciation() {
        if (!depreciates()) return BigDecimal.ZERO;
        return depreciable().subtract(depreciationBase).max(BigDecimal.ZERO)
                .divide(BigDecimal.valueOf(depreciationMonths), 2, RoundingMode.HALF_UP);
    }

    public YearMonth startMonth() {
        return YearMonth.from(depreciationStart);
    }

    // The last month depreciation is charged for.
    public YearMonth endMonth() {
        return depreciationMonths == null ? null : startMonth().plusMonths(depreciationMonths - 1L);
    }

    // Total depreciation that should have been charged by the end of `month` (opening included).
    // The last month takes whatever rounding left, so it ends exactly at cost minus residual.
    public BigDecimal expectedAccumulatedThrough(YearMonth month) {
        if (!depreciates()) return depreciationBase;
        long months = ChronoUnit.MONTHS.between(startMonth(), month) + 1;
        if (months <= 0) return depreciationBase;
        if (months >= depreciationMonths) return depreciable().max(depreciationBase);
        return depreciationBase.add(monthlyDepreciation().multiply(BigDecimal.valueOf(months))).min(depreciable());
    }
}

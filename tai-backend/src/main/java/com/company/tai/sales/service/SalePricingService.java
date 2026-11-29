package com.company.tai.sales.service;

import com.company.tai.company.repository.CompanySettingsRepository;
import com.company.tai.inventory.entity.Category;
import com.company.tai.inventory.entity.Product;
import com.company.tai.sales.dto.LineProfit;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;

// The profit on a sale line and the lowest price it may be sold at without a manager's approval.
// Margin = profit ÷ net selling price (after discount, before VAT), the way traders quote it:
// a 10% margin on a 10,000 cost means selling at no less than 11,111.11.
@Service
@RequiredArgsConstructor
public class SalePricingService {

    private static final BigDecimal HUNDRED = BigDecimal.valueOf(100);

    private final CompanySettingsRepository companySettingsRepository;

    @Transactional(readOnly = true)
    public BigDecimal defaultMinMargin() {
        return companySettingsRepository.findById(1L).map(s -> s.getMinMarginPercent()).orElse(BigDecimal.ZERO);
    }

    // The product's own minimum, else its category's (or that category's parent's), else the company's.
    public BigDecimal minMarginFor(Product product, BigDecimal companyDefault) {
        if (product.getMinMarginPercent() != null) return product.getMinMarginPercent();
        for (Category c = product.getCategory(); c != null; c = c.getParent()) {
            if (c.getMinMarginPercent() != null) return c.getMinMarginPercent();
        }
        return companyDefault;
    }

    // The lowest net unit price (after discount, before VAT) that still makes minMargin.
    public static BigDecimal minUnitPrice(BigDecimal unitCost, BigDecimal minMargin) {
        if (unitCost == null || unitCost.signum() <= 0) return BigDecimal.ZERO;
        BigDecimal keep = BigDecimal.ONE.subtract(minMargin.divide(HUNDRED, 6, RoundingMode.HALF_UP));
        return unitCost.divide(keep, 2, RoundingMode.CEILING);
    }

    public LineProfit evaluate(Product product, BigDecimal quantity, BigDecimal unitPrice, BigDecimal discountPercent,
                               BigDecimal unitCost, BigDecimal companyDefault) {
        BigDecimal cost = unitCost != null ? unitCost : product.getCostPrice();
        BigDecimal discount = discountPercent != null ? discountPercent : BigDecimal.ZERO;
        BigDecimal netUnitPrice = unitPrice.multiply(BigDecimal.ONE.subtract(discount.divide(HUNDRED, 6, RoundingMode.HALF_UP)))
                .setScale(2, RoundingMode.HALF_UP);
        BigDecimal revenue = unitPrice.multiply(quantity).multiply(BigDecimal.ONE.subtract(discount.divide(HUNDRED)))
                .setScale(2, RoundingMode.HALF_UP);
        BigDecimal lineCost = cost.multiply(quantity).setScale(2, RoundingMode.HALF_UP);
        BigDecimal profit = revenue.subtract(lineCost);
        BigDecimal minMargin = minMarginFor(product, companyDefault);
        BigDecimal minPrice = minUnitPrice(cost, minMargin);
        boolean costMissing = cost.signum() <= 0;
        return new LineProfit(cost.setScale(2, RoundingMode.HALF_UP), netUnitPrice, revenue, lineCost, profit,
                marginPercent(profit, revenue), minMargin, minPrice,
                !costMissing && netUnitPrice.compareTo(minPrice) < 0, costMissing);
    }

    public static BigDecimal marginPercent(BigDecimal profit, BigDecimal revenue) {
        return revenue.signum() == 0 ? null : profit.multiply(HUNDRED).divide(revenue, 1, RoundingMode.HALF_UP);
    }
}

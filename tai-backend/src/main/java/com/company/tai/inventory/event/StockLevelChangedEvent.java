package com.company.tai.inventory.event;

import java.math.BigDecimal;

/**
 * Published whenever a product's quantity in a warehouse changes. Listeners that react to it
 * (the reorder automation) run only after the change has been committed.
 */
public record StockLevelChangedEvent(
        Long productId,
        Long warehouseId,
        BigDecimal previousQuantity,
        BigDecimal newQuantity,
        BigDecimal reorderLevel
) {
    public boolean ranOut() {
        return previousQuantity.signum() > 0 && newQuantity.signum() <= 0;
    }

    /** At or below the reorder level now, or was before (so an open suggestion may need closing). */
    public boolean concernsReorderLevel() {
        if (reorderLevel == null || reorderLevel.signum() <= 0) return false;
        return newQuantity.compareTo(reorderLevel) <= 0 || previousQuantity.compareTo(reorderLevel) <= 0;
    }
}

package com.company.tai.inventory.repository;

import com.company.tai.inventory.entity.StockItem;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.Optional;

public interface StockItemRepository extends JpaRepository<StockItem, Long> {
    Optional<StockItem> findByProductIdAndWarehouseId(Long productId, Long warehouseId);

    // Row lock for read-modify-write of a quantity, so concurrent movements of the same product in
    // the same warehouse queue up instead of overwriting each other.
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT si FROM StockItem si WHERE si.product.id = :productId AND si.warehouse.id = :warehouseId")
    Optional<StockItem> findForUpdate(@Param("productId") Long productId, @Param("warehouseId") Long warehouseId);
    List<StockItem> findByProductId(Long productId);
    List<StockItem> findByWarehouseId(Long warehouseId);

    @Query("SELECT si FROM StockItem si WHERE si.quantity <= si.product.reorderLevel")
    List<StockItem> findLowStock();
}

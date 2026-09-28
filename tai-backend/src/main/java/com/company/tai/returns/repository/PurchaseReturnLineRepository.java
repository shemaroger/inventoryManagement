package com.company.tai.returns.repository;

import com.company.tai.returns.entity.PurchaseReturnLine;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.math.BigDecimal;

public interface PurchaseReturnLineRepository extends JpaRepository<PurchaseReturnLine, Long> {

    @Query("SELECT COALESCE(SUM(l.quantity), 0) FROM PurchaseReturnLine l WHERE l.purchaseOrderLine.id = :poLineId")
    BigDecimal sumQuantityByPurchaseOrderLineId(@Param("poLineId") Long purchaseOrderLineId);
}

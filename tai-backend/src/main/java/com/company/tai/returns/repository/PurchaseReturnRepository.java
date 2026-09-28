package com.company.tai.returns.repository;

import com.company.tai.returns.entity.PurchaseReturn;
import com.company.tai.returns.entity.RefundMethod;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.math.BigDecimal;
import java.util.List;

public interface PurchaseReturnRepository extends JpaRepository<PurchaseReturn, Long> {

    List<PurchaseReturn> findByPurchaseOrderIdOrderByCreatedAtAsc(Long purchaseOrderId);

    @Query("SELECT COALESCE(SUM(r.totalAmount), 0) FROM PurchaseReturn r WHERE r.purchaseOrder.id = :poId AND r.refundMethod = :method")
    BigDecimal sumTotalByPurchaseOrderAndMethod(@Param("poId") Long purchaseOrderId, @Param("method") RefundMethod method);

    @Query("SELECT COALESCE(SUM(r.totalAmount), 0) FROM PurchaseReturn r WHERE r.purchaseOrder.id = :poId AND r.refundMethod <> :method")
    BigDecimal sumTotalByPurchaseOrderAndMethodNot(@Param("poId") Long purchaseOrderId, @Param("method") RefundMethod method);

    @Query("SELECT r FROM PurchaseReturn r WHERE " +
           "(:search IS NULL OR LOWER(r.returnNumber) LIKE LOWER(CONCAT('%', CAST(:search AS string), '%')) " +
           "OR LOWER(r.purchaseOrder.supplier.name) LIKE LOWER(CONCAT('%', CAST(:search AS string), '%')) " +
           "OR CAST(r.purchaseOrder.id AS string) LIKE CONCAT('%', CAST(:search AS string), '%')) " +
           "ORDER BY r.createdAt DESC")
    Page<PurchaseReturn> search(@Param("search") String search, Pageable pageable);
}

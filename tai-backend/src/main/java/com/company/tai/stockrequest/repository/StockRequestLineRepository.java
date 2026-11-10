package com.company.tai.stockrequest.repository;

import com.company.tai.stockrequest.entity.StockRequestLine;
import com.company.tai.stockrequest.entity.StockRequestStatus;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.Instant;
import java.util.Collection;
import java.util.List;

public interface StockRequestLineRepository extends JpaRepository<StockRequestLine, Long> {

    // Lines for this product/warehouse on a request in one of `statuses` — used to stop the same
    // product being requested twice while a request for it is still in flight.
    @Query("SELECT l FROM StockRequestLine l WHERE l.product.id = :productId " +
           "AND l.stockRequest.warehouse.id = :warehouseId AND l.stockRequest.status IN :statuses")
    List<StockRequestLine> findByProductAndWarehouseAndStatusIn(@Param("productId") Long productId,
                                                                @Param("warehouseId") Long warehouseId,
                                                                @Param("statuses") Collection<StockRequestStatus> statuses);

    // Same product/warehouse rejected or cancelled since `since` — the auto-generation cooldown.
    @Query("SELECT COUNT(l) > 0 FROM StockRequestLine l WHERE l.product.id = :productId " +
           "AND l.stockRequest.warehouse.id = :warehouseId " +
           "AND l.stockRequest.status IN (com.company.tai.stockrequest.entity.StockRequestStatus.REJECTED, " +
           "com.company.tai.stockrequest.entity.StockRequestStatus.CANCELLED) " +
           "AND l.stockRequest.updatedAt >= :since")
    boolean wasTurnedDownSince(@Param("productId") Long productId, @Param("warehouseId") Long warehouseId,
                               @Param("since") Instant since);
}

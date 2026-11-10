package com.company.tai.stockrequest.repository;

import com.company.tai.stockrequest.entity.StockRequest;
import com.company.tai.stockrequest.entity.StockRequestStatus;
import jakarta.persistence.LockModeType;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Optional;

public interface StockRequestRepository extends JpaRepository<StockRequest, Long> {

    // `search` matches the request number or the warehouse name.
    @Query("SELECT r FROM StockRequest r WHERE " +
           "(:status IS NULL OR r.status = :status) AND " +
           "(:warehouseId IS NULL OR r.warehouse.id = :warehouseId) AND " +
           "(:search IS NULL OR LOWER(r.requestNumber) LIKE LOWER(CONCAT('%', CAST(:search AS string), '%')) " +
           "OR LOWER(r.warehouse.name) LIKE LOWER(CONCAT('%', CAST(:search AS string), '%'))) " +
           "ORDER BY r.createdAt DESC")
    Page<StockRequest> search(@Param("status") StockRequestStatus status,
                              @Param("warehouseId") Long warehouseId,
                              @Param("search") String search,
                              Pageable pageable);

    long countByStatus(StockRequestStatus status);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT r FROM StockRequest r WHERE r.id = :id")
    Optional<StockRequest> findByIdForUpdate(@Param("id") Long id);
}

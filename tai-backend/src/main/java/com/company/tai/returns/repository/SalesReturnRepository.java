package com.company.tai.returns.repository;

import com.company.tai.returns.entity.SalesReturn;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.math.BigDecimal;
import java.util.List;

public interface SalesReturnRepository extends JpaRepository<SalesReturn, Long> {

    List<SalesReturn> findBySaleIdOrderByCreatedAtAsc(Long saleId);

    List<SalesReturn> findBySaleIdInOrderByReturnDateAsc(List<Long> saleIds);

    @Query("SELECT COALESCE(SUM(r.creditedAmount), 0) FROM SalesReturn r WHERE r.sale.id = :saleId")
    BigDecimal sumCreditedBySale(@Param("saleId") Long saleId);

    @Query("SELECT COALESCE(SUM(r.refundedAmount), 0) FROM SalesReturn r WHERE r.sale.id = :saleId")
    BigDecimal sumRefundedBySale(@Param("saleId") Long saleId);

    // `search` matches the credit-note number, the customer's name, the sale id, or the sale's
    // invoice number — whichever reference the customer brings back with the goods.
    @Query("SELECT r FROM SalesReturn r WHERE " +
           "(:search IS NULL OR LOWER(r.returnNumber) LIKE LOWER(CONCAT('%', CAST(:search AS string), '%')) " +
           "OR LOWER(r.sale.customer.name) LIKE LOWER(CONCAT('%', CAST(:search AS string), '%')) " +
           "OR CAST(r.sale.id AS string) LIKE CONCAT('%', CAST(:search AS string), '%') " +
           "OR LOWER(r.sale.invoiceNumber) LIKE LOWER(CONCAT('%', CAST(:search AS string), '%'))) " +
           "ORDER BY r.createdAt DESC")
    Page<SalesReturn> search(@Param("search") String search, Pageable pageable);
}

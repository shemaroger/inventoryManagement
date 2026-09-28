package com.company.tai.returns.repository;

import com.company.tai.returns.entity.SalesReturnLine;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.math.BigDecimal;

public interface SalesReturnLineRepository extends JpaRepository<SalesReturnLine, Long> {

    @Query("SELECT COALESCE(SUM(l.quantity), 0) FROM SalesReturnLine l WHERE l.saleLine.id = :saleLineId")
    BigDecimal sumQuantityBySaleLineId(@Param("saleLineId") Long saleLineId);
}

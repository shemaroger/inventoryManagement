package com.company.tai.opening.repository;

import com.company.tai.opening.entity.OpeningBalance;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Optional;

public interface OpeningBalanceRepository extends JpaRepository<OpeningBalance, Long> {
    Optional<OpeningBalance> findFirstByStatusOrderByIdDesc(String status);
}

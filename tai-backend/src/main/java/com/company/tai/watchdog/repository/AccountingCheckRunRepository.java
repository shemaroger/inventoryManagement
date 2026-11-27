package com.company.tai.watchdog.repository;

import com.company.tai.watchdog.entity.AccountingCheckRun;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Optional;

public interface AccountingCheckRunRepository extends JpaRepository<AccountingCheckRun, Long> {
    Optional<AccountingCheckRun> findFirstByFinishedAtNotNullOrderByIdDesc();
}

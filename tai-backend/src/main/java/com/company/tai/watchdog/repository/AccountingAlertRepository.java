package com.company.tai.watchdog.repository;

import com.company.tai.watchdog.entity.AccountingAlert;
import com.company.tai.watchdog.entity.AlertStatus;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Collection;
import java.util.List;

public interface AccountingAlertRepository extends JpaRepository<AccountingAlert, Long> {

    List<AccountingAlert> findByStatusIn(Collection<AlertStatus> statuses);

    List<AccountingAlert> findByStatusOrderBySeverityAscFirstDetectedAtDesc(AlertStatus status);

    Page<AccountingAlert> findByStatusInOrderByLastDetectedAtDesc(Collection<AlertStatus> statuses, Pageable pageable);

    long countByStatus(AlertStatus status);
}

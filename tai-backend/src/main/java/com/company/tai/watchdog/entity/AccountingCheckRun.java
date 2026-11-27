package com.company.tai.watchdog.entity;

import jakarta.persistence.*;
import lombok.*;

import java.time.Instant;

@Entity
@Table(name = "accounting_check_runs")
@Getter @Setter @NoArgsConstructor @AllArgsConstructor @Builder
public class AccountingCheckRun {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    // SCHEDULED or MANUAL
    @Column(nullable = false, length = 20)
    private String trigger;

    @Column(name = "started_at", nullable = false)
    private Instant startedAt;

    @Column(name = "finished_at")
    private Instant finishedAt;

    @Column(name = "checks_run", nullable = false)
    private int checksRun;

    @Column(name = "checks_failed", nullable = false)
    private int checksFailed;

    @Column(name = "new_alerts", nullable = false)
    private int newAlerts;

    @Column(nullable = false)
    private int resolved;

    @Column(name = "open_alerts", nullable = false)
    private int openAlerts;

    // JSON: {"CODE": "OK" | "ISSUES" | "ERROR: …"}
    @Column(columnDefinition = "TEXT")
    private String results;
}

package com.company.tai.watchdog.entity;

import com.company.tai.user.entity.User;
import jakarta.persistence.*;
import lombok.*;

import java.math.BigDecimal;
import java.time.Instant;

@Entity
@Table(name = "accounting_alerts")
@Getter @Setter @NoArgsConstructor @AllArgsConstructor @Builder
public class AccountingAlert {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "check_code", nullable = false, length = 50)
    private String checkCode;

    @Column(name = "alert_key", nullable = false, length = 150)
    private String alertKey;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 10)
    private AlertSeverity severity;

    @Column(nullable = false)
    private String title;

    @Column(nullable = false, length = 2000)
    private String details;

    private BigDecimal amount;

    private String link;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    @Builder.Default
    private AlertStatus status = AlertStatus.OPEN;

    @Column(name = "times_detected", nullable = false)
    @Builder.Default
    private int timesDetected = 1;

    @Column(name = "first_detected_at", nullable = false)
    private Instant firstDetectedAt;

    @Column(name = "last_detected_at", nullable = false)
    private Instant lastDetectedAt;

    @Column(name = "resolved_at")
    private Instant resolvedAt;

    @Column(name = "dismissed_at")
    private Instant dismissedAt;

    @ManyToOne
    @JoinColumn(name = "dismissed_by")
    private User dismissedBy;

    @Column(name = "dismiss_reason")
    private String dismissReason;
}

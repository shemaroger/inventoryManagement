package com.company.tai.watchdog.entity;

public enum AlertStatus {
    OPEN,
    // Seen and accepted ("we know, it's fine"): still tracked, no longer counted as open.
    DISMISSED,
    // The check no longer finds the problem.
    RESOLVED
}

package com.company.tai.watchdog.entity;

public enum AlertSeverity {
    // The books are wrong or something wasn't posted: fix now.
    CRITICAL,
    // Probably wrong, or will become wrong: look into it.
    WARNING,
    // Worth a look; may well be fine.
    INFO
}

package com.company.tai.notification.dto;

import com.company.tai.notification.entity.NotificationSeverity;
import com.company.tai.notification.entity.NotificationType;

/** What to tell people: shown in the app and, unless {@code email} is false, also emailed. */
public record NotificationMessage(
        NotificationType type,
        NotificationSeverity severity,
        String title,
        String message,
        String link,
        boolean email
) {}

package com.company.tai.notification.dto;

import com.company.tai.notification.entity.NotificationSeverity;
import com.company.tai.notification.entity.NotificationType;

import java.time.Instant;

public record NotificationDto(
        Long id,
        NotificationType type,
        NotificationSeverity severity,
        String title,
        String message,
        String link,
        boolean read,
        Instant createdAt
) {}

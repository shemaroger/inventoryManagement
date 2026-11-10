package com.company.tai.notification.service;

/** Exposes package-private helpers of NotificationService to tests in other packages. */
public final class NotificationServiceAccess {
    private NotificationServiceAccess() {}

    public static boolean canReceiveMail(String email) {
        return NotificationService.canReceiveMail(email);
    }
}

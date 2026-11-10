package com.company.tai.notification;

import com.company.tai.notification.service.NotificationServiceAccess;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class NotificationMailGuardTest {

    @Test
    void realAddressesAreEmailed() {
        assertTrue(NotificationServiceAccess.canReceiveMail("owner@gmail.com"));
        assertTrue(NotificationServiceAccess.canReceiveMail("stores@mapleco.rw"));
        assertTrue(NotificationServiceAccess.canReceiveMail("a@tai.com"));
    }

    @Test
    void reservedTestDomainsAreNot() {
        assertFalse(NotificationServiceAccess.canReceiveMail("sreq-e2e-admin-1@tai.local"));
        assertFalse(NotificationServiceAccess.canReceiveMail("x@example.com"));
        assertFalse(NotificationServiceAccess.canReceiveMail("x@mail.example.org"));
        assertFalse(NotificationServiceAccess.canReceiveMail("x@shop.test"));
        assertFalse(NotificationServiceAccess.canReceiveMail("x@localhost"));
        assertFalse(NotificationServiceAccess.canReceiveMail(""));
        assertFalse(NotificationServiceAccess.canReceiveMail(null));
    }
}

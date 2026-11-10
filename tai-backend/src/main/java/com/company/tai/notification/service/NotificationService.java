package com.company.tai.notification.service;

import com.company.tai.common.exception.ResourceNotFoundException;
import com.company.tai.notification.EmailService;
import com.company.tai.notification.dto.NotificationDto;
import com.company.tai.notification.dto.NotificationMessage;
import com.company.tai.notification.entity.Notification;
import com.company.tai.notification.repository.NotificationRepository;
import com.company.tai.user.entity.User;
import com.company.tai.user.repository.UserRepository;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.task.TaskExecutor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.time.Instant;
import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/**
 * Delivers a {@link NotificationMessage} to people: an in-app notification for each recipient,
 * saved in the caller's transaction (so it disappears if the action rolls back), and an email
 * sent only after that transaction commits, on a background thread — a slow or failing mail
 * server never delays or undoes the business action itself.
 */
@Service
@Slf4j
public class NotificationService {

    private final NotificationRepository notificationRepository;
    private final UserRepository userRepository;
    private final EmailService emailService;
    private final NotificationEmailRenderer renderer;
    private final TaskExecutor executor;
    private final boolean emailEnabled;

    public NotificationService(NotificationRepository notificationRepository,
                               UserRepository userRepository,
                               EmailService emailService,
                               NotificationEmailRenderer renderer,
                               @Qualifier("notificationExecutor") TaskExecutor executor,
                               @Value("${app.notifications.email-enabled:true}") boolean emailEnabled) {
        this.notificationRepository = notificationRepository;
        this.userRepository = userRepository;
        this.emailService = emailService;
        this.renderer = renderer;
        this.executor = executor;
        this.emailEnabled = emailEnabled;
    }

    /** Everyone active who holds any of the permissions, minus {@code exclude} (usually whoever acted). */
    @Transactional(readOnly = true)
    public List<User> usersWithAnyPermission(Set<String> permissionCodes, User exclude) {
        return userRepository.findActiveWithAnyPermission(permissionCodes).stream()
                .filter(u -> exclude == null || !u.getId().equals(exclude.getId()))
                .toList();
    }

    @Transactional
    public int send(Collection<User> recipients, NotificationMessage message) {
        Map<Long, User> unique = new LinkedHashMap<>();
        for (User u : recipients) {
            if (u != null && u.isActive()) unique.putIfAbsent(u.getId(), u);
        }
        if (unique.isEmpty()) return 0;

        List<PendingEmail> emails = new ArrayList<>();
        for (User user : unique.values()) {
            Notification saved = notificationRepository.save(Notification.builder()
                    .user(user)
                    .type(message.type())
                    .severity(message.severity())
                    .title(truncate(message.title(), 200))
                    .message(truncate(message.message(), 2000))
                    .link(message.link())
                    .build());
            if (message.email() && emailEnabled && canReceiveMail(user.getEmail())) {
                emails.add(new PendingEmail(saved.getId(), user.getEmail(), user.getFullName()));
            }
        }

        if (!emails.isEmpty()) {
            Runnable dispatch = () -> emails.forEach(e -> executor.execute(() -> deliver(e, message)));
            if (TransactionSynchronizationManager.isSynchronizationActive()) {
                TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                    @Override
                    public void afterCommit() {
                        dispatch.run();
                    }
                });
            } else {
                dispatch.run();
            }
        }
        return unique.size();
    }

    @Transactional(readOnly = true)
    public Page<NotificationDto> list(User user, boolean unreadOnly, Pageable pageable) {
        return notificationRepository.findForUser(user.getId(), unreadOnly, pageable).map(NotificationService::toDto);
    }

    @Transactional(readOnly = true)
    public Map<String, Object> summary(User user) {
        Long latestId = notificationRepository.findLatestIdForUser(user.getId());
        return Map.of(
                "unreadCount", notificationRepository.countByUserIdAndReadAtIsNull(user.getId()),
                "latestId", Objects.requireNonNullElse(latestId, 0L));
    }

    @Transactional
    public NotificationDto markRead(User user, Long id) {
        Notification n = notificationRepository.findByIdAndUserId(id, user.getId())
                .orElseThrow(() -> new ResourceNotFoundException("Notification not found with id: " + id));
        if (n.getReadAt() == null) n.setReadAt(Instant.now());
        return toDto(n);
    }

    @Transactional
    public int markAllRead(User user) {
        return notificationRepository.markAllRead(user.getId(), Instant.now());
    }

    private void deliver(PendingEmail email, NotificationMessage message) {
        try {
            emailService.sendHtml(email.address(), "[Tai] " + message.title(),
                    renderer.text(email.name(), message), renderer.html(email.name(), message));
            if (emailService.isEnabled()) notificationRepository.markEmailed(email.notificationId(), Instant.now());
        } catch (Exception e) {
            // The in-app notification is already saved; a lost email must not surface as an error anywhere.
            log.warn("Notification email '{}' could not be sent: {}", message.title(), e.getMessage());
        }
    }

    // Reserved names (RFC 2606 / 6761) can never receive mail — typically accounts left behind by
    // automated tests. Sending to them only produces bounces through the real mail account.
    static boolean canReceiveMail(String email) {
        if (email == null || email.isBlank() || !email.contains("@")) return false;
        String domain = email.substring(email.lastIndexOf('@') + 1).toLowerCase(Locale.ROOT);
        return !(domain.equals("localhost") || domain.endsWith(".local") || domain.endsWith(".localhost")
                || domain.endsWith(".test") || domain.endsWith(".invalid") || domain.endsWith(".example")
                || domain.matches("(.+\\.)?example\\.(com|net|org)"));
    }

    private static String truncate(String s, int max) {
        if (s == null) return "";
        return s.length() <= max ? s : s.substring(0, max - 1) + "…";
    }

    static NotificationDto toDto(Notification n) {
        return new NotificationDto(n.getId(), n.getType(), n.getSeverity(), n.getTitle(), n.getMessage(),
                n.getLink(), n.getReadAt() != null, n.getCreatedAt());
    }

    private record PendingEmail(Long notificationId, String address, String name) {}
}

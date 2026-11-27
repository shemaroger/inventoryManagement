package com.company.tai.watchdog.service;

import com.company.tai.common.exception.BusinessRuleException;
import com.company.tai.common.exception.ResourceNotFoundException;
import com.company.tai.notification.dto.NotificationMessage;
import com.company.tai.notification.entity.NotificationSeverity;
import com.company.tai.notification.entity.NotificationType;
import com.company.tai.notification.service.NotificationService;
import com.company.tai.user.entity.User;
import com.company.tai.user.repository.UserRepository;
import com.company.tai.watchdog.check.AccountingCheck;
import com.company.tai.watchdog.check.AccountingChecks;
import com.company.tai.watchdog.check.Finding;
import com.company.tai.watchdog.dto.AlertDto;
import com.company.tai.watchdog.dto.HealthSummaryDto;
import com.company.tai.watchdog.entity.*;
import com.company.tai.watchdog.repository.AccountingAlertRepository;
import com.company.tai.watchdog.repository.AccountingCheckRunRepository;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.ObjectMapper;
import lombok.RequiredArgsConstructor;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.*;
import java.util.concurrent.locks.ReentrantLock;
import java.util.stream.Collectors;

/**
 * Runs every accounting check, keeps one alert per problem (opened when first found, updated
 * while it lasts, resolved automatically once it's gone) and tells the accounting people about
 * new problems.
 */
@Service
@RequiredArgsConstructor
public class AccountingWatchdogService {

    private static final Logger log = LoggerFactory.getLogger(AccountingWatchdogService.class);
    private static final Set<String> RECIPIENT_PERMISSIONS = Set.of("ACCOUNTING_VIEW");
    private static final ObjectMapper JSON = new ObjectMapper();

    private final AccountingChecks checks;
    private final AccountingAlertRepository alertRepository;
    private final AccountingCheckRunRepository runRepository;
    private final NotificationService notificationService;
    private final UserRepository userRepository;
    private final ReentrantLock running = new ReentrantLock();

    @Transactional
    public HealthSummaryDto run(String trigger) {
        // One run at a time; a second request while one is going just gets the latest results.
        if (!running.tryLock()) return summary();
        try {
            return doRun(trigger);
        } finally {
            running.unlock();
        }
    }

    private HealthSummaryDto doRun(String trigger) {
        Instant now = Instant.now();
        AccountingCheckRun run = runRepository.save(AccountingCheckRun.builder().trigger(trigger).startedAt(now).build());
        Map<String, AccountingAlert> live = alertRepository.findByStatusIn(List.of(AlertStatus.OPEN, AlertStatus.DISMISSED)).stream()
                .collect(Collectors.toMap(AccountingAlert::getAlertKey, a -> a, (a, b) -> a));
        Map<String, String> results = new LinkedHashMap<>();
        List<AccountingAlert> opened = new ArrayList<>();
        int resolved = 0, failed = 0;

        for (AccountingCheck check : checks.all()) {
            List<Finding> findings;
            try {
                findings = check.run().get();
            } catch (Exception e) {
                // A failing check must not resolve its alerts — we simply don't know this time.
                failed++;
                results.put(check.code(), "ERROR: " + Optional.ofNullable(e.getMessage()).orElse(e.getClass().getSimpleName()));
                log.warn("Accounting check {} failed", check.code(), e);
                continue;
            }
            results.put(check.code(), findings.isEmpty() ? "OK" : "ISSUES");
            Set<String> found = new HashSet<>();
            for (Finding f : findings) {
                String key = check.code() + (f.subject() == null || f.subject().isEmpty() ? "" : ":" + f.subject());
                if (key.length() > 150) key = key.substring(0, 150);
                found.add(key);
                AccountingAlert alert = live.get(key);
                if (alert == null) {
                    alert = AccountingAlert.builder().checkCode(check.code()).alertKey(key).firstDetectedAt(now).build();
                    opened.add(alert);
                } else {
                    alert.setTimesDetected(alert.getTimesDetected() + 1);
                }
                alert.setSeverity(f.severity());
                alert.setTitle(truncate(f.title(), 255));
                alert.setDetails(truncate(f.details(), 2000));
                alert.setAmount(f.amount());
                alert.setLink(f.link());
                alert.setLastDetectedAt(now);
                alertRepository.save(alert);
            }
            for (AccountingAlert alert : live.values()) {
                if (alert.getCheckCode().equals(check.code()) && !found.contains(alert.getAlertKey())) {
                    alert.setStatus(AlertStatus.RESOLVED);
                    alert.setResolvedAt(now);
                    resolved++;
                }
            }
        }

        run.setFinishedAt(Instant.now());
        run.setChecksRun(results.size());
        run.setChecksFailed(failed);
        run.setNewAlerts(opened.size());
        run.setResolved(resolved);
        alertRepository.flush();
        run.setOpenAlerts((int) alertRepository.countByStatus(AlertStatus.OPEN));
        try {
            run.setResults(JSON.writeValueAsString(results));
        } catch (Exception ignored) {
            run.setResults("{}");
        }
        notifyNew(opened);
        log.info("Accounting checks ({}): {} run, {} failed, {} new, {} resolved, {} open",
                trigger, results.size(), failed, opened.size(), resolved, run.getOpenAlerts());
        return summary();
    }

    // One notification per run (not one per problem), to the people who look after the books.
    // Information-level findings only show on the page.
    private void notifyNew(List<AccountingAlert> opened) {
        List<AccountingAlert> worth = opened.stream().filter(a -> a.getSeverity() != AlertSeverity.INFO).toList();
        if (worth.isEmpty()) return;
        boolean critical = worth.stream().anyMatch(a -> a.getSeverity() == AlertSeverity.CRITICAL);
        String title = worth.size() == 1 ? worth.get(0).getTitle() : worth.size() + " new problems found in the books";
        String message = worth.size() == 1 ? worth.get(0).getDetails()
                : worth.stream().limit(8).map(a -> "• " + a.getTitle()).collect(Collectors.joining("\n"))
                + (worth.size() > 8 ? "\n…and " + (worth.size() - 8) + " more" : "");
        List<User> recipients = notificationService.usersWithAnyPermission(RECIPIENT_PERMISSIONS, null);
        notificationService.send(recipients, new NotificationMessage(NotificationType.ACCOUNTING_ALERT,
                critical ? NotificationSeverity.CRITICAL : NotificationSeverity.WARNING,
                title, message, "/accounting-health", critical));
    }

    @Transactional(readOnly = true)
    public HealthSummaryDto summary() {
        List<AccountingAlert> live = alertRepository.findByStatusIn(List.of(AlertStatus.OPEN, AlertStatus.DISMISSED));
        Map<String, Long> openByCheck = live.stream().filter(a -> a.getStatus() == AlertStatus.OPEN)
                .collect(Collectors.groupingBy(AccountingAlert::getCheckCode, Collectors.counting()));
        Optional<AccountingCheckRun> last = runRepository.findFirstByFinishedAtNotNullOrderByIdDesc();
        Map<String, String> results = last.map(r -> parse(r.getResults())).orElse(Map.of());
        List<HealthSummaryDto.CheckStatus> statuses = checks.all().stream().map(c -> {
            String r = results.get(c.code());
            String status = r == null ? "NOT_RUN" : r.startsWith("ERROR") ? "ERROR" : r;
            return new HealthSummaryDto.CheckStatus(c.code(), c.name(), c.description(), status,
                    r != null && r.startsWith("ERROR") ? r.substring(Math.min(r.length(), 7)) : null, openByCheck.getOrDefault(c.code(), 0L));
        }).toList();
        long critical = live.stream().filter(a -> a.getStatus() == AlertStatus.OPEN && a.getSeverity() == AlertSeverity.CRITICAL).count();
        long warning = live.stream().filter(a -> a.getStatus() == AlertStatus.OPEN && a.getSeverity() == AlertSeverity.WARNING).count();
        long info = live.stream().filter(a -> a.getStatus() == AlertStatus.OPEN && a.getSeverity() == AlertSeverity.INFO).count();
        long dismissed = live.stream().filter(a -> a.getStatus() == AlertStatus.DISMISSED).count();
        return new HealthSummaryDto(critical + warning + info, critical, warning, info, dismissed,
                last.map(AccountingCheckRun::getFinishedAt).orElse(null), last.map(AccountingCheckRun::getTrigger).orElse(null), statuses);
    }

    // Open alerts, most serious first; or the history (resolved and dismissed).
    @Transactional(readOnly = true)
    public List<AlertDto> open() {
        Map<String, String> names = checkNames();
        return alertRepository.findByStatusOrderBySeverityAscFirstDetectedAtDesc(AlertStatus.OPEN).stream()
                .map(a -> toDto(a, names)).toList();
    }

    @Transactional(readOnly = true)
    public Page<AlertDto> history(Pageable pageable) {
        Map<String, String> names = checkNames();
        return alertRepository.findByStatusInOrderByLastDetectedAtDesc(List.of(AlertStatus.DISMISSED, AlertStatus.RESOLVED), pageable)
                .map(a -> toDto(a, names));
    }

    // "We know, it's fine": stays tracked (and resolves itself when it goes away) but stops counting as open.
    @Transactional
    public AlertDto dismiss(Long id, String reason) {
        AccountingAlert a = find(id);
        if (a.getStatus() != AlertStatus.OPEN) throw new BusinessRuleException("Only an open alert can be dismissed");
        if (a.getSeverity() == AlertSeverity.CRITICAL) {
            throw new BusinessRuleException("Critical problems can't be dismissed — they mean the books are wrong; fix the cause and it resolves itself");
        }
        a.setStatus(AlertStatus.DISMISSED);
        a.setDismissedAt(Instant.now());
        a.setDismissedBy(currentUser());
        a.setDismissReason(reason.trim());
        return toDto(a, checkNames());
    }

    @Transactional
    public AlertDto reopen(Long id) {
        AccountingAlert a = find(id);
        if (a.getStatus() != AlertStatus.DISMISSED) throw new BusinessRuleException("Only a dismissed alert can be reopened");
        a.setStatus(AlertStatus.OPEN);
        a.setDismissedAt(null);
        a.setDismissedBy(null);
        a.setDismissReason(null);
        return toDto(a, checkNames());
    }

    private Map<String, String> checkNames() {
        return checks.all().stream().collect(Collectors.toMap(AccountingCheck::code, AccountingCheck::name));
    }

    private AlertDto toDto(AccountingAlert a, Map<String, String> names) {
        return new AlertDto(a.getId(), a.getCheckCode(), names.getOrDefault(a.getCheckCode(), a.getCheckCode()), a.getSeverity(),
                a.getTitle(), a.getDetails(), a.getAmount(), a.getLink(), a.getStatus(), a.getTimesDetected(),
                a.getFirstDetectedAt(), a.getLastDetectedAt(), a.getResolvedAt(), a.getDismissedAt(),
                a.getDismissedBy() != null ? a.getDismissedBy().getFullName() : null, a.getDismissReason());
    }

    private AccountingAlert find(Long id) {
        return alertRepository.findById(id).orElseThrow(() -> new ResourceNotFoundException("Alert not found with id: " + id));
    }

    private User currentUser() {
        var auth = SecurityContextHolder.getContext().getAuthentication();
        return auth == null ? null : userRepository.findByEmail(auth.getName()).orElse(null);
    }

    private static Map<String, String> parse(String json) {
        try {
            return json == null ? Map.of() : JSON.readValue(json, new TypeReference<Map<String, String>>() {});
        } catch (Exception e) {
            return Map.of();
        }
    }

    private static String truncate(String s, int max) {
        return s == null || s.length() <= max ? s : s.substring(0, max - 1) + "…";
    }
}

package com.company.tai.notification;

import jakarta.mail.MessagingException;
import jakarta.mail.internet.MimeMessage;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.mail.MailException;
import org.springframework.mail.MailPreparationException;
import org.springframework.mail.SimpleMailMessage;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.mail.javamail.MimeMessageHelper;
import org.springframework.stereotype.Service;

@Service
@RequiredArgsConstructor
@Slf4j
public class EmailService {

    private final JavaMailSender mailSender;

    @Value("${app.mail.from}")
    private String fromAddress;

    // Off for automated test runs (see the Surefire config in pom.xml) so tests never send real
    // email through the configured account — hundreds of test logins would otherwise hit the
    // provider's sending limits and bounce off fake addresses.
    @Value("${app.mail.enabled:true}")
    private boolean enabled;

    public void send(String to, String subject, String body) {
        if (!enabled) {
            log.debug("Email disabled (app.mail.enabled=false) — not sending '{}'", subject);
            return;
        }
        SimpleMailMessage message = new SimpleMailMessage();
        message.setFrom(fromAddress);
        message.setTo(to);
        message.setSubject(subject);
        message.setText(body);
        sendWithRetry(to, () -> mailSender.send(message));
    }

    /** Sends an HTML email with a plain-text alternative for clients that don't show HTML. */
    public void sendHtml(String to, String subject, String textBody, String htmlBody) {
        if (!enabled) {
            log.debug("Email disabled (app.mail.enabled=false) — not sending '{}'", subject);
            return;
        }
        MimeMessage message = mailSender.createMimeMessage();
        try {
            MimeMessageHelper helper = new MimeMessageHelper(message, true, "UTF-8");
            helper.setFrom(fromAddress);
            helper.setTo(to);
            helper.setSubject(subject);
            helper.setText(textBody, htmlBody);
        } catch (MessagingException e) {
            throw new MailPreparationException("Could not build email '" + subject + "'", e);
        }
        sendWithRetry(to, () -> mailSender.send(message));
    }

    public boolean isEnabled() {
        return enabled;
    }

    private void sendWithRetry(String to, Runnable send) {
        try {
            send.run();
        } catch (MailException first) {
            // SMTP providers (Gmail especially) occasionally drop a connection mid-send ("[EOF]"),
            // e.g. after a network change. One quick retry on a fresh connection fixes most of these.
            log.warn("Email to {} failed ({}), retrying once", mask(to), first.getMessage());
            sleepBriefly();
            send.run();
        }
    }

    static String mask(String email) {
        return email.replaceAll("(^.{2}).*(@.*$)", "$1***$2");
    }

    private static void sleepBriefly() {
        try {
            Thread.sleep(1000);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }
}

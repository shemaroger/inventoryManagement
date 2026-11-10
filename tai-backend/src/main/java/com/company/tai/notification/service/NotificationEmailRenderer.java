package com.company.tai.notification.service;

import com.company.tai.notification.dto.NotificationMessage;
import com.company.tai.notification.entity.NotificationSeverity;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import org.springframework.web.util.HtmlUtils;

/** Builds the branded HTML (and plain-text) email for a notification. Inline styles only — email clients ignore stylesheets. */
@Component
public class NotificationEmailRenderer {

    private final String frontendUrl;

    public NotificationEmailRenderer(@Value("${app.frontend-url:http://localhost:5173}") String frontendUrl) {
        this.frontendUrl = frontendUrl.endsWith("/") ? frontendUrl.substring(0, frontendUrl.length() - 1) : frontendUrl;
    }

    public String text(String recipientName, NotificationMessage m) {
        StringBuilder sb = new StringBuilder();
        sb.append("Hello ").append(firstName(recipientName)).append(",\n\n");
        sb.append(m.title()).append("\n\n").append(m.message()).append("\n");
        if (m.link() != null) sb.append("\nOpen in Tai: ").append(frontendUrl).append(m.link()).append("\n");
        sb.append("\n— Tai, Mapleco inventory system\nYou receive this because of your role in Tai.");
        return sb.toString();
    }

    public String html(String recipientName, NotificationMessage m) {
        String accent = switch (m.severity() == null ? NotificationSeverity.INFO : m.severity()) {
            case CRITICAL -> "#c0392b";
            case WARNING -> "#e2690a";
            case SUCCESS -> "#1baf7a";
            case INFO -> "#2a64ad";
        };
        String label = switch (m.severity() == null ? NotificationSeverity.INFO : m.severity()) {
            case CRITICAL -> "Urgent";
            case WARNING -> "Action needed";
            case SUCCESS -> "Update";
            case INFO -> "Notice";
        };
        String body = esc(m.message()).replace("\n", "<br>");
        String button = m.link() == null ? "" : """
                <tr><td style="padding:8px 32px 28px">
                  <a href="%s" style="display:inline-block;background:#e2690a;color:#ffffff;text-decoration:none;font-weight:600;font-size:14px;padding:11px 22px;border-radius:999px">Open in Tai</a>
                </td></tr>""".formatted(esc(frontendUrl + m.link()));
        return """
                <!doctype html>
                <html><body style="margin:0;padding:0;background:#eef2f7;font-family:Segoe UI,Arial,sans-serif;color:#0b1c30">
                <table role="presentation" width="100%%" cellpadding="0" cellspacing="0" style="background:#eef2f7;padding:24px 12px">
                  <tr><td align="center">
                    <table role="presentation" width="100%%" cellpadding="0" cellspacing="0" style="max-width:560px;background:#ffffff;border-radius:14px;overflow:hidden;border:1px solid #d4dee9">
                      <tr><td style="background:#1e3a5f;padding:18px 32px;border-bottom:3px solid #e2690a">
                        <span style="color:#ffffff;font-size:18px;font-weight:700;letter-spacing:.3px">Tai</span>
                        <span style="color:#a9bdd3;font-size:13px">&nbsp;·&nbsp;Mapleco inventory</span>
                      </td></tr>
                      <tr><td style="padding:28px 32px 6px">
                        <span style="display:inline-block;background:%s;color:#ffffff;font-size:11px;font-weight:700;text-transform:uppercase;letter-spacing:.6px;padding:3px 10px;border-radius:999px">%s</span>
                        <p style="margin:16px 0 4px;font-size:14px;color:#4a6b95">Hello %s,</p>
                        <h1 style="margin:0 0 12px;font-size:20px;line-height:1.3;color:#0b1c30">%s</h1>
                        <p style="margin:0 0 16px;font-size:14px;line-height:1.6;color:#16304f">%s</p>
                      </td></tr>
                      %s
                      <tr><td style="padding:16px 32px;background:#f6f8fb;border-top:1px solid #eef2f7;font-size:12px;color:#7e9bbd">
                        You receive this email because of your role in Tai. It was sent automatically — please don't reply.
                      </td></tr>
                    </table>
                  </td></tr>
                </table>
                </body></html>
                """.formatted(accent, label, esc(firstName(recipientName)), esc(m.title()), body, button);
    }

    private static String firstName(String fullName) {
        if (fullName == null || fullName.isBlank()) return "there";
        return fullName.trim().split("\\s+")[0];
    }

    private static String esc(String s) {
        return s == null ? "" : HtmlUtils.htmlEscape(s);
    }
}

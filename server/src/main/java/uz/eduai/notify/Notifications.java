package uz.eduai.notify;

import java.time.Instant;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.web.util.HtmlUtils;

import uz.eduai.auth.MailService;
import uz.eduai.core.Db;
import uz.eduai.core.Settings;

/**
 * Emails about the subscription: a receipt when a payment completes, and a reminder
 * three days before Pro ends. Sent in the background, so payment systems never wait for email.
 */
@Service
public class Notifications {

    private static final Logger log = LoggerFactory.getLogger(Notifications.class);
    private static final ZoneId TZ = ZoneId.of("Asia/Tashkent");
    private static final String[] MONTHS = {"yanvar", "fevral", "mart", "aprel", "may", "iyun", "iyul",
            "avgust", "sentabr", "oktabr", "noyabr", "dekabr"};

    private final MailService mail;
    private final Db db;
    private final Settings settings;
    private final ExecutorService background = Executors.newSingleThreadExecutor(r -> {
        Thread t = new Thread(r, "eduai-mail");
        t.setDaemon(true);
        return t;
    });

    public Notifications(MailService mail, Db db, Settings settings) {
        this.mail = mail;
        this.db = db;
        this.settings = settings;
    }

    /** Runs the work after the current transaction commits (or now, without one), in the background. */
    private void afterCommit(Runnable work) {
        if (TransactionSynchronizationManager.isSynchronizationActive()) {
            TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                @Override
                public void afterCommit() {
                    background.submit(work);
                }
            });
        } else {
            background.submit(work);
        }
    }

    /** Sends an email in the background (the request does not wait for the mail service). */
    public void sendLater(MailService.Mail message) {
        background.submit(() -> {
            try {
                mail.send(message);
            } catch (Exception e) {
                log.error("Email to {} failed", message.to(), e);
            }
        });
    }

    // ---------- payment receipt ----------

    public void paymentReceipt(long paymentId) {
        afterCommit(() -> sendReceipt(paymentId));
    }

    private void sendReceipt(long paymentId) {
        if (!mail.enabled()) return;
        try {
            Map<String, Object> r = db.row("""
                    SELECT u."email", u."name", p.amount, p.provider, up.pro_until
                    FROM payments p
                    JOIN "user" u ON u."id" = p.user_id
                    JOIN user_plans up ON up.user_id = p.user_id
                    WHERE p.id = ? AND p.status = 'paid'""", paymentId);
            if (r == null) return;
            String until = uzDate((Instant) r.get("pro_until"));
            String amount = String.format("%,d", Db.toLong(r.get("amount"))).replace(',', ' ');
            String provider = switch (String.valueOf(r.get("provider"))) {
                case "payme" -> "Payme";
                case "click" -> "Click";
                case "uzum" -> "Uzum Bank";
                default -> String.valueOf(r.get("provider"));
            };
            String text = greeting(r) + "\n\nTo‘lovingiz qabul qilindi: " + amount + " so‘m (" + provider + ").\n"
                    + "EDUAI Pro " + until + " gacha faol.\n\nRahmat!\nEDUAI\n" + settings.siteUrl() + "/app";
            String html = box(greeting(r),
                    "<p>To‘lovingiz qabul qilindi: <strong>" + amount + " so‘m</strong> (" + provider + ").</p>"
                            + "<p>EDUAI Pro <strong>" + until + "</strong> gacha faol.</p>",
                    settings.siteUrl() + "/app", "O‘qishni davom ettirish");
            mail.send(new MailService.Mail((String) r.get("email"), "EDUAI — to‘lov qabul qilindi", text, html));
        } catch (Exception e) {
            log.error("Payment receipt email failed for payment {}", paymentId, e);
        }
    }

    // ---------- expiry reminder ----------

    /** Emails everyone whose Pro ends within 3 days, once per subscription period. Returns how many. */
    public int sendExpiryReminders() {
        if (!mail.enabled()) return 0;
        List<Map<String, Object>> due = db.rows("""
                SELECT up.user_id, up.pro_until, u."email", u."name"
                FROM user_plans up JOIN "user" u ON u."id" = up.user_id
                WHERE up.pro_until > NOW() AND up.pro_until <= NOW() + interval '3 days'
                  AND up.reminder_sent_for IS DISTINCT FROM up.pro_until""");
        int sent = 0;
        for (Map<String, Object> r : due) {
            try {
                String until = uzDate((Instant) r.get("pro_until"));
                String link = settings.siteUrl() + "/pro";
                String text = greeting(r) + "\n\nEDUAI Pro obunangiz " + until + " da tugaydi.\n"
                        + "Kuniga 30 tagacha AI so‘rovi bilan o‘qishni davom ettirish uchun obunani yangilang:\n"
                        + link + "\n\nEDUAI";
                String html = box(greeting(r),
                        "<p>EDUAI Pro obunangiz <strong>" + until + "</strong> da tugaydi.</p>"
                                + "<p>Kuniga 30 tagacha AI so‘rovi bilan o‘qishni davom ettirish uchun obunani yangilang.</p>",
                        link, "Obunani yangilash");
                mail.send(new MailService.Mail((String) r.get("email"), "EDUAI — Pro obunangiz " + until + " da tugaydi", text, html));
                db.update("UPDATE user_plans SET reminder_sent_for = pro_until WHERE user_id = ? AND pro_until = ?",
                        r.get("user_id"), Db.ts((Instant) r.get("pro_until")));
                sent++;
            } catch (Exception e) {
                log.error("Expiry reminder failed for user {}", r.get("user_id"), e);
            }
        }
        return sent;
    }

    // ---------- helpers ----------

    /** 30-dekabr 2026 (Tashkent time). */
    public static String uzDate(Instant instant) {
        ZonedDateTime d = instant.atZone(TZ);
        return d.getDayOfMonth() + "-" + MONTHS[d.getMonthValue() - 1] + " " + d.getYear();
    }

    private static String greeting(Map<String, Object> r) {
        String name = (String) r.get("name");
        return name == null || name.isBlank() ? "Salom!" : "Salom, " + name + "!";
    }

    private static String box(String greeting, String bodyHtml, String link, String button) {
        return """
                <div style="font-family:Arial,sans-serif;max-width:480px;margin:0 auto;padding:24px;color:#25262B">
                  <p style="font-size:20px;font-weight:700;margin:0 0 16px">EDU<span style="color:#2E4268">AI</span></p>
                  <p>%s</p>
                  %s
                  <p style="margin:28px 0"><a href="%s" style="background:#2E4268;color:#fff;padding:14px 24px;border-radius:999px;text-decoration:none;font-weight:600">%s</a></p>
                </div>""".formatted(HtmlUtils.htmlEscape(greeting), bodyHtml, HtmlUtils.htmlEscape(link), button);
    }
}

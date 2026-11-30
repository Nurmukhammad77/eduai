package uz.eduai.notify;

import java.util.LinkedHashMap;
import java.util.Map;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import uz.eduai.core.Db;
import uz.eduai.core.Settings;

/**
 * Housekeeping, so the free 1 GB database does not slowly fill up, plus the Pro expiry reminders.
 * Runs every 6 hours and once shortly after start (a sleeping free server may miss the schedule).
 */
@Component
public class Maintenance {

    private static final Logger log = LoggerFactory.getLogger(Maintenance.class);

    private final Db db;
    private final Notifications notifications;
    private final Settings settings;

    public Maintenance(Db db, Notifications notifications, Settings settings) {
        this.db = db;
        this.notifications = notifications;
        this.settings = settings;
    }

    @Scheduled(cron = "0 15 */6 * * *", zone = "Asia/Tashkent")
    public void scheduled() {
        runAll();
    }

    @EventListener(ApplicationReadyEvent.class)
    public void onStart() {
        if ("0".equals(settings.get("MAINTENANCE_ON_START"))) return;
        Thread t = new Thread(this::runAll, "eduai-maintenance");
        t.setDaemon(true);
        t.start();
    }

    public void runAll() {
        try {
            Map<String, Integer> removed = cleanup();
            int reminders = notifications.sendExpiryReminders();
            log.info("Maintenance: removed {}, expiry reminders sent: {}", removed, reminders);
        } catch (Exception e) {
            log.error("Maintenance failed", e);
        }
    }

    /** Deletes expired sessions and tokens and old rate-limit counters. */
    public Map<String, Integer> cleanup() {
        Map<String, Integer> out = new LinkedHashMap<>();
        out.put("sessions", db.update("DELETE FROM \"session\" WHERE \"expiresAt\" < NOW()"));
        out.put("tokens", db.update("DELETE FROM \"verification\" WHERE \"expiresAt\" < NOW() - interval '1 day'"));
        out.put("rateLimits", db.update("DELETE FROM \"rateLimit\" WHERE \"lastRequest\" < ?",
                System.currentTimeMillis() - 2L * 24 * 60 * 60 * 1000));
        return out;
    }
}

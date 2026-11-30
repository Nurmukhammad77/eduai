package uz.eduai;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.Map;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

import uz.eduai.TestSupport.Browser;
import uz.eduai.auth.MailService;
import uz.eduai.notify.Maintenance;
import uz.eduai.notify.Notifications;
import uz.eduai.payments.PaymentService;

/** Database housekeeping, Pro expiry reminders, payment receipts and page-view counting. */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class MaintenanceTest {

    @DynamicPropertySource
    static void props(DynamicPropertyRegistry r) {
        TestSupport.configure(r, "maintenance_test", Map.of("ADMIN_EMAILS", "owner@example.com"));
    }

    @LocalServerPort int port;
    @Autowired JdbcTemplate jdbc;
    @Autowired Maintenance maintenance;
    @Autowired Notifications notifications;
    @Autowired PaymentService payments;
    @Autowired MailService mail;

    private void waitForMail(int count) throws InterruptedException {
        for (int i = 0; i < 50 && mail.outbox.size() < count; i++) Thread.sleep(100);
    }

    @Test
    void cleanupRemovesOnlyExpiredRows() {
        Browser b = new Browser(port);
        b.ip = "10.12.0.1";
        String id = b.signUp("clean@example.com");
        jdbc.update("INSERT INTO session (id, \"expiresAt\", token, \"createdAt\", \"updatedAt\", \"userId\") VALUES ('old-s', NOW() - interval '1 day', 'old-token-hash', NOW(), NOW(), ?)", id);
        jdbc.update("INSERT INTO verification (id, identifier, value, \"expiresAt\") VALUES ('old-v', 'reset-password:x', ?, NOW() - interval '3 days')", id);
        jdbc.update("INSERT INTO \"rateLimit\" (id, key, count, \"lastRequest\") VALUES ('old-r', 'sign-in:1.2.3.4', 3, ?)", System.currentTimeMillis() - 5L * 86400000);

        Map<String, Integer> removed = maintenance.cleanup();
        assertEquals(1, removed.get("sessions"));
        assertEquals(1, removed.get("tokens"));
        assertTrue(removed.get("rateLimits") >= 1);
        assertEquals(200, b.get("/api/profile").status(), "the live session is untouched");
    }

    @Test
    void expiryReminderOncePerPeriodAndPaymentReceipt() throws Exception {
        Browser b = new Browser(port);
        b.ip = "10.12.0.2";
        String id = b.signUp("expiring@example.com");
        jdbc.update("INSERT INTO user_plans (user_id, plan, pro_until) VALUES (?, 'pro', NOW() + interval '2 days')", id);
        mail.outbox.clear();

        assertEquals(1, notifications.sendExpiryReminders());
        assertEquals(1, mail.outbox.size());
        assertEquals("expiring@example.com", mail.outbox.get(0).to());
        assertTrue(mail.outbox.get(0).subject().contains("tugaydi"));
        assertTrue(mail.outbox.get(0).text().contains("/pro"));
        assertEquals(0, notifications.sendExpiryReminders(), "only once for the same end date");

        // Renewing: a receipt arrives, and the new period gets its own reminder later.
        long pay = jdbc.queryForObject("INSERT INTO payments (user_id, provider, amount, days, status) VALUES (?, 'payme', 49000, 30, 'pending') RETURNING id", Long.class, id);
        mail.outbox.clear();
        payments.markPaid(pay);
        waitForMail(1);
        assertEquals(1, mail.outbox.size(), "payment receipt");
        assertTrue(mail.outbox.get(0).subject().contains("to‘lov qabul qilindi"));
        assertTrue(mail.outbox.get(0).text().contains("49 000 so‘m") && mail.outbox.get(0).text().contains("Payme"));
        assertEquals(0, notifications.sendExpiryReminders(), "32 days left: no reminder yet");
        jdbc.update("UPDATE user_plans SET pro_until = NOW() + interval '1 day' WHERE user_id = ?", id);
        assertEquals(1, notifications.sendExpiryReminders(), "a new end date gets a new reminder");
    }

    @Test
    void pageViewsAreCountedForAdmin() throws Exception {
        Browser visitor = new Browser(port);
        visitor.get("/");
        visitor.get("/index.html");
        visitor.get("/features");
        visitor.get("/css/style.css"); // not a page
        visitor.get("/api/config");    // not a page

        Browser owner = new Browser(port);
        owner.ip = "10.12.0.3";
        String id = owner.signUp("owner@example.com");
        jdbc.update("UPDATE \"user\" SET \"emailVerified\" = true WHERE id = ?", id);
        int home = 0;
        for (int i = 0; i < 50 && home < 2; i++) {
            Thread.sleep(100);
            Integer v = jdbc.queryForObject("SELECT COALESCE(sum(views), 0)::int FROM page_views WHERE path = '/'", Integer.class);
            home = v == null ? 0 : v;
        }
        assertEquals(2, home, "/ and /index.html count as the home page");
        assertEquals(1, jdbc.queryForObject("SELECT COALESCE(sum(views), 0)::int FROM page_views WHERE path = '/features'", Integer.class));
        assertEquals(0, jdbc.queryForObject("SELECT count(*)::int FROM page_views WHERE path LIKE '%css%' OR path LIKE '%api%'", Integer.class));

        var d = owner.get("/api/admin/summary").json();
        assertTrue(d.path("totals").path("views_today").asInt() >= 3);
        assertEquals("/", d.path("top_pages").get(0).path("path").asText());
        assertTrue(d.path("views_by_day").get(0).path("signups").asInt() >= 1);
    }
}

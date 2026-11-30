package uz.eduai;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

import uz.eduai.TestSupport.Browser;
import uz.eduai.payments.PaymentService;
import uz.eduai.web.Client;

/** Self-service account deletion. */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class AccountDeleteTest {

    @DynamicPropertySource
    static void props(DynamicPropertyRegistry r) {
        TestSupport.configure(r, "delete_test", Map.of());
    }

    @LocalServerPort int port;
    @Autowired JdbcTemplate jdbc;
    @Autowired PaymentService payments;

    @Test
    void studentDeletesTheirAccount() {
        Browser a = new Browser(port);
        a.ip = "10.11.0.1";
        String id = a.signUp("leaver@example.com");
        String device = a.cookies.get(Client.DEVICE_COOKIE);
        for (int i = 0; i < 3; i++) assertEquals(200, a.ask("Savol").status());
        long paid = jdbc.queryForObject("INSERT INTO payments (user_id, provider, amount, days, status) VALUES (?, 'click', 49000, 30, 'pending') RETURNING id", Long.class, id);
        payments.markPaid(paid);
        long pending = jdbc.queryForObject("INSERT INTO payments (user_id, provider, amount, days, status) VALUES (?, 'payme', 49000, 30, 'pending') RETURNING id", Long.class, id);

        assertEquals(401, new Browser(port).post("/api/account/delete", Map.of("email", "leaver@example.com")).status());
        var wrongEmail = a.post("/api/account/delete", Map.of("email", "other@example.com", "password", "password123"));
        assertEquals("EMAIL_MISMATCH", wrongEmail.json().path("code").asText());
        var wrongPassword = a.post("/api/account/delete", Map.of("email", "leaver@example.com", "password", "nope-nope"));
        assertEquals("INVALID_PASSWORD", wrongPassword.json().path("code").asText());
        assertEquals(1, jdbc.queryForObject("SELECT count(*) FROM \"user\" WHERE id = ?", Integer.class, id), "nothing deleted yet");

        var ok = a.post("/api/account/delete", Map.of("email", " Leaver@Example.com ", "password", "password123"));
        assertEquals(200, ok.status(), ok.text());
        assertEquals("null", a.get("/api/auth/get-session").text().trim(), "signed out");
        assertEquals(0, jdbc.queryForObject("SELECT count(*) FROM \"user\" WHERE id = ?", Integer.class, id));
        assertEquals(0, jdbc.queryForObject("SELECT count(*) FROM conversations WHERE user_id = ?", Integer.class, id));
        assertEquals(0, jdbc.queryForObject("SELECT count(*) FROM session WHERE \"userId\" = ?", Integer.class, id));
        assertEquals(0, jdbc.queryForObject("SELECT count(*) FROM user_plans WHERE user_id = ?", Integer.class, id));

        // Payments stay for accounting, without the person.
        List<Map<String, Object>> kept = jdbc.queryForList("SELECT user_id, status FROM payments WHERE id IN (?, ?) ORDER BY id", paid, pending);
        assertEquals(2, kept.size());
        assertNull(kept.get(0).get("user_id"));
        assertEquals("paid", kept.get(0).get("status"));
        // A payment that completes after the account is gone is recorded without errors.
        assertTrue(payments.markPaid(pending));

        // AI-use rows stay without the person and without the network address...
        assertEquals(0, jdbc.queryForObject("SELECT count(*) FROM ai_usage WHERE device_id = ? AND (user_id IS NOT NULL OR ip IS NOT NULL)", Integer.class, device));
        assertEquals(3, jdbc.queryForObject("SELECT count(*) FROM ai_usage WHERE device_id = ?", Integer.class, device));
        // ...so signing up again on the same browser gives no new free uses.
        Browser again = new Browser(port);
        again.ip = "10.11.0.2";
        again.signUp("leaver@example.com");
        again.cookies.put(Client.DEVICE_COOKIE, device);
        assertEquals("device_limit", again.ask("Savol").json().path("error").asText());
    }

    @Test
    void googleOnlyAccountNeedsJustTheEmail() {
        Browser g = new Browser(port);
        g.ip = "10.11.0.3";
        String id = g.signUp("google-user@example.com");
        jdbc.update("UPDATE account SET \"providerId\" = 'google', password = NULL WHERE \"userId\" = ?", id);
        assertEquals(200, g.post("/api/account/delete", Map.of("email", "google-user@example.com")).status());
        assertEquals(0, jdbc.queryForObject("SELECT count(*) FROM \"user\" WHERE id = ?", Integer.class, id));
    }
}

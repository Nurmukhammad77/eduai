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

/** The owner's admin panel: who may open it, and what it shows. */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class AdminTest {

    @DynamicPropertySource
    static void props(DynamicPropertyRegistry r) {
        TestSupport.configure(r, "admin_test", Map.of("ADMIN_EMAILS", " Boss@Example.com , other-admin@example.com"));
    }

    @LocalServerPort int port;
    @Autowired JdbcTemplate jdbc;

    @Test
    void onlyTheVerifiedOwnerSeesThePanel() {
        assertEquals(401, new Browser(port).get("/api/admin/summary").status(), "not signed in");

        Browser student = new Browser(port);
        student.ip = "10.6.0.1";
        student.signUp("student@example.com");
        assertEquals(404, student.get("/api/admin/summary").status(), "ordinary users get 404, as if it did not exist");

        // Someone registers the owner's address with a password (unverified): still no access.
        Browser boss = new Browser(port);
        boss.ip = "10.6.0.2";
        String bossId = boss.signUp("boss@example.com");
        assertEquals(404, boss.get("/api/admin/summary").status(), "unverified email is not enough");

        // After signing in with Google the email is verified -> access.
        jdbc.update("UPDATE \"user\" SET \"emailVerified\" = true WHERE id = ?", bossId);
        new Browser(port).postForm("/api/contact", Map.of("name", "Aziz <b>", "contact", "+998901112233", "message", "Narx qancha?"));
        var r = boss.get("/api/admin/summary");
        assertEquals(200, r.status(), r.text());
        var d = r.json();
        assertEquals(2, d.path("totals").path("users").asInt());
        assertTrue(d.path("totals").path("database_bytes").asLong() > 0);
        assertEquals("Aziz <b>", d.path("messages").get(0).path("name").asText(), "raw text; the page shows it with textContent");
        assertEquals(2, d.path("users").size());
        assertTrue(d.path("users").get(0).has("ai_uses"));

        var page = boss.get("/admin");
        assertEquals(200, page.status());
        assertTrue(page.text().contains("admin.js") && page.text().contains("noindex"));
    }
}

package uz.eduai;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.Map;

import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

import uz.eduai.TestSupport.Browser;
import uz.eduai.TestSupport.MockApi;

/** Email over Brevo's HTTPS API (for hosts that block SMTP, like Render's free plan). */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class BrevoMailTest {

    @DynamicPropertySource
    static void props(DynamicPropertyRegistry r) {
        TestSupport.configure(r, "brevo_test", Map.of(
                "MAIL_TRANSPORT", "real",
                "BREVO_API_KEY", "xkeysib-test",
                "BREVO_API_URL", MockApi.url() + "/brevo/v3/smtp/email",
                "MAIL_FROM", "sender@example.com"));
    }

    @LocalServerPort int port;

    @Test
    void resetEmailGoesThroughBrevo() {
        final int[] status = {201};
        MockApi.on("/brevo/v3/smtp/email", call -> new MockApi.Reply(status[0], Map.of("messageId", "<1@brevo>")));

        Browser b = new Browser(port);
        b.signUp("brevo-user@example.com");
        assertTrue(b.get("/api/config").json().path("passwordReset").asBoolean(), "Brevo key turns password reset on");

        int before = MockApi.callsTo("/brevo/v3/smtp/email").size();
        assertEquals(200, b.post("/api/auth/request-password-reset", Map.of("email", "brevo-user@example.com", "redirectTo", "/reset")).status());
        var call = MockApi.callsTo("/brevo/v3/smtp/email").get(before);
        assertEquals("xkeysib-test", call.headers().get("api-key"));
        var mail = call.json();
        assertEquals("sender@example.com", mail.path("sender").path("email").asText());
        assertEquals("EDUAI", mail.path("sender").path("name").asText());
        assertEquals("brevo-user@example.com", mail.path("to").get(0).path("email").asText());
        assertTrue(mail.path("subject").asText().contains("parolni tiklash"));
        assertTrue(mail.path("htmlContent").asText().contains("/api/auth/reset-password/"));
        assertTrue(mail.path("textContent").asText().contains("http://localhost:8888/api/auth/reset-password/"));

        // Brevo refusing (e.g. wrong key) is logged; the page still gets the same answer.
        status[0] = 401;
        Browser other = new Browser(port);
        other.ip = "10.2.2.2";
        assertEquals(200, other.post("/api/auth/request-password-reset", Map.of("email", "brevo-user@example.com", "redirectTo", "/reset")).status());
    }
}

package uz.eduai;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.net.URI;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

import uz.eduai.TestSupport.Browser;
import uz.eduai.auth.MailService;
import uz.eduai.auth.PasswordHasher;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class AuthTest {

    @DynamicPropertySource
    static void props(DynamicPropertyRegistry r) {
        TestSupport.configure(r, "auth_test", Map.of());
    }

    @LocalServerPort int port;
    @Autowired JdbcTemplate jdbc;
    @Autowired MailService mail;

    @Test
    void passwordHashesFromTheOldBetterAuthServerStillWork() {
        // Made by Better Auth (@better-auth/utils hashPassword) on the Netlify version.
        String old = "c846f922d8eb50c32f868f16aa14c393:aa600c8d464dfa5fd87b12b8c3221df29cb3a2d7633b337386f6e8b3c6d36429d8a90368fca72abea6b4bba9cf349788c139c2642e7f4d161a75315f01031c6b";
        assertTrue(PasswordHasher.verify(old, "parol-Ünïcode-123"));
        assertFalse(PasswordHasher.verify(old, "parol-Unicode-123"));
        String fresh = PasswordHasher.hash("password123");
        assertTrue(PasswordHasher.verify(fresh, "password123"));
        assertFalse(PasswordHasher.verify(fresh, "password124"));
        assertFalse(PasswordHasher.verify("garbage", "password123"));
    }

    @Test
    void existingNetlifyUserSignsInWithTheirOldPassword() {
        jdbc.update("INSERT INTO \"user\" (id, name, email, \"emailVerified\", \"createdAt\", \"updatedAt\") VALUES ('old1', 'Eski', 'old@example.com', false, NOW(), NOW())");
        jdbc.update("INSERT INTO account (id, \"accountId\", \"providerId\", \"userId\", password, \"createdAt\", \"updatedAt\") VALUES ('acc-old1', 'old1', 'credential', 'old1', ?, NOW(), NOW())",
                "c846f922d8eb50c32f868f16aa14c393:aa600c8d464dfa5fd87b12b8c3221df29cb3a2d7633b337386f6e8b3c6d36429d8a90368fca72abea6b4bba9cf349788c139c2642e7f4d161a75315f01031c6b");
        Browser b = new Browser(port);
        assertEquals(200, b.post("/api/auth/sign-in/email", Map.of("email", "OLD@example.com", "password", "parol-Ünïcode-123")).status());
        assertEquals("old1", b.get("/api/auth/get-session").json().path("user").path("id").asText());
    }

    @Test
    void signUpSignInSignOut() {
        Browser b = new Browser(port);
        var r = b.post("/api/auth/sign-up/email", Map.of("name", "Ali", "email", "Ali@Example.com", "password", "password123"));
        assertEquals(200, r.status(), r.text());
        assertEquals("ali@example.com", r.json().path("user").path("email").asText());
        assertTrue(r.setCookies().stream().anyMatch(c -> c.startsWith("eduai_session=") && c.contains("HttpOnly") && c.contains("SameSite=Lax")));
        assertTrue(b.cookies.containsKey("eduai_did"), "device cookie is given on auth responses");
        String token = b.cookies.get("eduai_session");
        assertEquals(0, jdbc.queryForObject("SELECT count(*) FROM session WHERE token = ?", Integer.class, token),
                "the database keeps only a hash of the session token");

        assertEquals("Ali", b.get("/api/auth/get-session").json().path("user").path("name").asText());

        var dup = new Browser(port).post("/api/auth/sign-up/email", Map.of("name", "Ali", "email", "ali@example.com", "password", "password123"));
        assertEquals(422, dup.status());
        assertEquals("USER_ALREADY_EXISTS", dup.json().path("code").asText());

        var shortPw = new Browser(port).post("/api/auth/sign-up/email", Map.of("name", "Vali", "email", "vali@example.com", "password", "short"));
        assertEquals("PASSWORD_TOO_SHORT", shortPw.json().path("code").asText());

        assertEquals(200, b.post("/api/auth/sign-out", Map.of()).status());
        var anon = b.get("/api/auth/get-session");
        assertEquals(200, anon.status());
        assertEquals("null", anon.text().trim(), "signed out: the page gets null, like before");

        var wrong = b.post("/api/auth/sign-in/email", Map.of("email", "ali@example.com", "password", "wrong-password"));
        assertEquals(401, wrong.status());
        assertEquals("INVALID_EMAIL_OR_PASSWORD", wrong.json().path("code").asText());
        var unknown = b.post("/api/auth/sign-in/email", Map.of("email", "nobody@example.com", "password", "password123"));
        assertEquals("INVALID_EMAIL_OR_PASSWORD", unknown.json().path("code").asText(), "same answer: no account leak");

        assertEquals(200, b.post("/api/auth/sign-in/email", Map.of("email", "ali@example.com", "password", "password123")).status());
        assertEquals(401, new Browser(port).get("/api/profile").status(), "API needs sign-in");
    }

    @Test
    void profileChangesAndOtherSessionsAreSignedOut() {
        Browser phone = new Browser(port);
        phone.signUp("sara@example.com");
        Browser laptop = new Browser(port);
        laptop.post("/api/auth/sign-in/email", Map.of("email", "sara@example.com", "password", "password123"));
        assertEquals(200, laptop.get("/api/profile").status());

        assertEquals(200, phone.post("/api/auth/update-user", Map.of("name", "Sara K")).status());
        assertEquals("Sara K", phone.get("/api/profile").json().path("user").path("name").asText());
        assertEquals("credential", phone.get("/api/auth/list-accounts").json().get(0).path("providerId").asText());

        var bad = phone.post("/api/auth/change-password", Map.of("currentPassword", "nope-nope", "newPassword", "new-password-1", "revokeOtherSessions", true));
        assertEquals("INVALID_PASSWORD", bad.json().path("code").asText());
        assertEquals(200, phone.post("/api/auth/change-password",
                Map.of("currentPassword", "password123", "newPassword", "new-password-1", "revokeOtherSessions", true)).status());
        assertEquals(200, phone.get("/api/profile").status(), "this device stays signed in");
        assertEquals(401, laptop.get("/api/profile").status(), "the other device is signed out");
    }

    @Test
    void forgotPasswordFlow() {
        Browser b = new Browser(port);
        b.signUp("reset@example.com");
        mail.outbox.clear();
        assertTrue(b.get("/api/config").json().path("passwordReset").asBoolean());

        Browser stranger = new Browser(port);
        stranger.ip = "10.1.1.1";
        assertEquals(200, stranger.post("/api/auth/request-password-reset", Map.of("email", "reset@example.com", "redirectTo", "/reset")).status());
        assertEquals(1, resetMails().size());
        assertEquals(200, stranger.post("/api/auth/request-password-reset", Map.of("email", "nobody@example.com", "redirectTo", "/reset")).status());
        assertEquals(1, resetMails().size(), "unknown email: same answer, no email");

        Matcher m = Pattern.compile("https?://\\S+").matcher(resetMails().get(0).text());
        assertTrue(m.find());
        URI link = URI.create(m.group());
        assertTrue(link.toString().startsWith(TestSupport.SITE + "/api/auth/reset-password/"));
        var redirect = stranger.get(link.getRawPath() + "?" + link.getRawQuery());
        assertEquals(302, redirect.status());
        URI location = URI.create(redirect.header("location"));
        assertEquals("/reset", location.getPath());
        String token = location.getQuery().replace("token=", "");

        assertEquals(200, stranger.post("/api/auth/reset-password", Map.of("newPassword", "brand-new-pass", "token", token)).status());
        assertEquals(401, b.get("/api/profile").status(), "sessions with the old password are ended");
        assertEquals(401, stranger.post("/api/auth/sign-in/email", Map.of("email", "reset@example.com", "password", "password123")).status());
        assertEquals(200, stranger.post("/api/auth/sign-in/email", Map.of("email", "reset@example.com", "password", "brand-new-pass")).status());
        var again = stranger.post("/api/auth/reset-password", Map.of("newPassword", "another-pass-3", "token", token));
        assertEquals(400, again.status());
        assertEquals("INVALID_TOKEN", again.json().path("code").asText());
        assertEquals(302, stranger.get("/api/auth/reset-password/nope?callbackURL=/reset").status());
        assertTrue(stranger.get("/api/auth/reset-password/nope?callbackURL=https://evil.example/x").header("location").startsWith("/reset?error="),
                "never redirects to another site");
    }

    private java.util.List<MailService.Mail> resetMails() {
        return mail.outbox.stream().filter(m -> m.subject().contains("parolni tiklash")).toList();
    }

    private MailService.Mail waitForMail(String to, String subjectPart) throws InterruptedException {
        for (int i = 0; i < 50; i++) {
            var found = mail.outbox.stream().filter(m -> m.to().equals(to) && m.subject().contains(subjectPart)).toList();
            if (!found.isEmpty()) return found.get(found.size() - 1);
            Thread.sleep(100);
        }
        throw new AssertionError("no email \"" + subjectPart + "\" to " + to);
    }

    @Test
    void emailVerificationLink() throws Exception {
        Browser b = new Browser(port);
        b.ip = "10.20.0.1";
        b.signUp("verify-me@example.com");
        var mailMsg = waitForMail("verify-me@example.com", "tasdiqlang");
        Matcher m = Pattern.compile("https?://\\S+").matcher(mailMsg.text());
        assertTrue(m.find());
        URI link = URI.create(m.group());
        assertEquals(TestSupport.SITE + "/api/auth/verify-email", link.getScheme() + "://" + link.getAuthority() + link.getPath());

        assertTrue(!b.get("/api/profile").json().path("user").path("email_verified").asBoolean());
        var go = b.get(link.getRawPath() + "?" + link.getRawQuery());
        assertEquals(302, go.status());
        assertEquals("/profile?verified=1", go.header("location"));
        assertTrue(b.get("/api/profile").json().path("user").path("email_verified").asBoolean());
        assertEquals("/profile?verified=0", b.get(link.getRawPath() + "?" + link.getRawQuery()).header("location"), "the link works once");
        assertEquals("ALREADY_VERIFIED", b.post("/api/auth/send-verification-email", Map.of()).json().path("code").asText());

        Browser other = new Browser(port);
        other.ip = "10.20.0.2";
        other.signUp("resend@example.com");
        assertEquals(200, other.post("/api/auth/send-verification-email", Map.of()).status());
        assertEquals(401, new Browser(port).post("/api/auth/send-verification-email", Map.of()).status());
    }

    @Test
    void signUpIsLimitedPerNetwork() {
        Browser b = new Browser(port);
        b.ip = "10.50.50.50";
        for (int i = 0; i < 5; i++) {
            assertEquals(200, b.post("/api/auth/sign-up/email", Map.of("name", "Bot", "email", "bot" + i + "@example.com", "password", "password123")).status());
        }
        var sixth = b.post("/api/auth/sign-up/email", Map.of("name", "Bot", "email", "bot6@example.com", "password", "password123"));
        assertEquals(429, sixth.status());
        Browser other = new Browser(port);
        other.ip = "10.50.50.51";
        assertEquals(200, other.post("/api/auth/sign-up/email", Map.of("name", "Ok", "email", "ok@example.com", "password", "password123")).status());
        assertTrue(jdbc.queryForObject("SELECT count(*) FROM \"rateLimit\"", Integer.class) > 0, "counters live in the database");
    }

    @Test
    void crossSiteRequestsAreBlocked() {
        Browser evil = new Browser(port);
        evil.origin = "https://evil.example";
        assertEquals(403, evil.post("/api/auth/sign-up/email", Map.of("name", "X", "email", "x@example.com", "password", "password123")).status());
        evil.origin = null; // server-to-server calls (no Origin) still work, e.g. payment callbacks
        assertEquals(400, evil.post("/api/auth/sign-up/email", Map.of("name", "X", "email", "bad", "password", "password123")).status());
    }

    @Test
    void pagesPrettyUrlsAnd404() {
        Browser b = new Browser(port);
        var home = b.get("/");
        assertEquals(200, home.status());
        assertTrue(home.text().contains("EDUAI"));
        assertEquals("nosniff", home.header("x-content-type-options"));
        assertEquals("DENY", home.header("x-frame-options"));
        assertTrue(home.header("content-security-policy").contains("script-src 'self'"), "scripts only from this site");

        var login = b.get("/login");
        assertEquals(200, login.status());
        assertTrue(login.text().contains("data-auth"));
        assertEquals(200, b.get("/login.html").status());
        assertEquals(200, b.get("/css/style.css").status());

        var missing = b.get("/no-such-page");
        assertEquals(404, missing.status());
        assertTrue(missing.text().contains("topilmadi"));
        assertEquals(404, b.get("/a/b/c.png").status());
        var api = b.get("/api/nothing-here");
        assertEquals(404, api.status());
        assertEquals("not_found", api.json().path("error").asText());
    }

    @Test
    void contactFormIsSaved() {
        Browser b = new Browser(port);
        var r = b.postForm("/api/contact", Map.of("name", "Aziz", "contact", "+998901234567", "plan", "Pro", "message", "Salom", "bot-field", ""));
        assertEquals(200, r.status());
        assertEquals(1, jdbc.queryForObject("SELECT count(*) FROM contact_messages WHERE name = 'Aziz'", Integer.class));
        var spam = b.postForm("/api/contact", Map.of("name", "Bot", "contact", "x", "bot-field", "filled"));
        assertEquals(200, spam.status());
        assertEquals(0, jdbc.queryForObject("SELECT count(*) FROM contact_messages WHERE name = 'Bot'", Integer.class));
        assertEquals(400, b.postForm("/api/contact", Map.of("name", "", "contact", "")).status());
        assertNotNull(b.get("/api/config").json().get("google"));
    }
}

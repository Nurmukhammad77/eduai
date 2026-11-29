package uz.eduai;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.net.URI;
import java.util.HashMap;
import java.util.Map;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

import uz.eduai.TestSupport.Browser;
import uz.eduai.TestSupport.MockApi;

/** "Sign in with Google" against a simulated Google. */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class GoogleAuthTest {

    @DynamicPropertySource
    static void props(DynamicPropertyRegistry r) {
        TestSupport.configure(r, "google_test", Map.of(
                "GOOGLE_CLIENT_ID", "client-123",
                "GOOGLE_CLIENT_SECRET", "secret-456",
                "GOOGLE_TOKEN_URL", MockApi.url() + "/google/token",
                "GOOGLE_USERINFO_URL", MockApi.url() + "/google/userinfo"));
    }

    @LocalServerPort int port;
    @Autowired JdbcTemplate jdbc;

    /** Who "Google" says the user is, by authorization code. */
    static final Map<String, Map<String, Object>> PEOPLE = new HashMap<>();

    static {
        MockApi.on("/google/token", call -> {
            String code = call.body().replaceAll(".*code=([^&]+).*", "$1");
            boolean ok = call.body().contains("client_secret=secret-456") && call.body().contains("code_verifier=");
            return ok && PEOPLE.containsKey(code) ? new MockApi.Reply(200, Map.of("access_token", "at-" + code))
                    : new MockApi.Reply(400, Map.of("error", "invalid_grant"));
        });
        MockApi.on("/google/userinfo", call -> {
            String code = call.headers().getOrDefault("authorization", "").replace("Bearer at-", "");
            return new MockApi.Reply(200, PEOPLE.get(code));
        });
    }

    /** Starts the Google flow from the browser and returns from "Google" with this code. */
    private TestSupport.Browser.Res googleLogin(Browser b, String startPath, Map<String, Object> body, String code) {
        var start = b.post(startPath, body);
        assertEquals(200, start.status(), start.text());
        URI url = URI.create(start.json().path("url").asText());
        assertTrue(url.getQuery().contains("client_id=client-123"));
        assertTrue(url.getQuery().contains("code_challenge_method=S256"));
        assertTrue(url.getQuery().contains("redirect_uri=" + TestSupport.SITE + "/api/auth/callback/google"));
        String state = url.getQuery().replaceAll(".*state=([^&]+).*", "$1");
        return b.get("/api/auth/callback/google?code=" + code + "&state=" + state);
    }

    @Test
    void googleSignInLinkingAndSafety() {
        PEOPLE.put("new", Map.of("sub", "g-1", "email", "Lola@Gmail.com", "email_verified", true, "name", "Lola", "picture", "https://x/p.png"));
        PEOPLE.put("taken", Map.of("sub", "g-2", "email", "victim@gmail.com", "email_verified", true, "name", "V"));
        PEOPLE.put("link", Map.of("sub", "g-3", "email", "own@gmail.com", "email_verified", true, "name", "O"));
        PEOPLE.put("wrongmail", Map.of("sub", "g-4", "email", "someone-else@gmail.com", "email_verified", true, "name", "S"));

        Browser b = new Browser(port);
        assertTrue(b.get("/api/config").json().path("google").asBoolean());
        var done = googleLogin(b, "/api/auth/sign-in/social",
                Map.of("provider", "google", "callbackURL", "/app", "errorCallbackURL", "/login?error=google"), "new");
        assertEquals(302, done.status());
        assertEquals("/app", done.header("location"));
        var session = b.get("/api/auth/get-session").json().path("user");
        assertEquals("lola@gmail.com", session.path("email").asText());
        assertTrue(session.path("emailVerified").asBoolean());

        // Signing in again finds the same account.
        Browser again = new Browser(port);
        googleLogin(again, "/api/auth/sign-in/social", Map.of("provider", "google", "callbackURL", "/app"), "new");
        assertEquals(session.path("id").asText(), again.get("/api/auth/get-session").json().path("user").path("id").asText());
        assertEquals(1, jdbc.queryForObject("SELECT count(*) FROM \"user\" WHERE email = 'lola@gmail.com'", Integer.class));

        // Someone registered victim@gmail.com with a password (unverified): Google must not take it over silently.
        new Browser(port).signUp("victim@gmail.com");
        Browser v = new Browser(port);
        var blocked = googleLogin(v, "/api/auth/sign-in/social",
                Map.of("provider", "google", "callbackURL", "/app", "errorCallbackURL", "/login?error=google"), "taken");
        assertEquals("/login?error=google&error=account_not_linked", blocked.header("location"));
        assertEquals("null", v.get("/api/auth/get-session").text().trim());

        // Linking from inside the account (same email) works; then Google sign-in works.
        Browser own = new Browser(port);
        own.ip = "10.8.0.1";
        own.signUp("own@gmail.com");
        var linked = googleLogin(own, "/api/auth/link-social",
                Map.of("provider", "google", "callbackURL", "/app?linked=google", "errorCallbackURL", "/app?link_error=1"), "link");
        assertEquals("/app?linked=google", linked.header("location"));
        assertTrue(own.get("/api/auth/list-accounts").text().contains("google"));
        Browser fresh = new Browser(port);
        googleLogin(fresh, "/api/auth/sign-in/social", Map.of("provider", "google", "callbackURL", "/app"), "link");
        assertEquals("own@gmail.com", fresh.get("/api/auth/get-session").json().path("user").path("email").asText());

        // A Google account with another email cannot be linked.
        var mismatch = googleLogin(own, "/api/auth/link-social",
                Map.of("provider", "google", "callbackURL", "/app?linked=google", "errorCallbackURL", "/app?link_error=1"), "wrongmail");
        assertTrue(mismatch.header("location").startsWith("/app?link_error=1&error="));

        // The callback must come back to the same browser that started it (state cookie).
        Browser attacker = new Browser(port);
        var start = attacker.post("/api/auth/sign-in/social", Map.of("provider", "google", "callbackURL", "/app"));
        String state = URI.create(start.json().path("url").asText()).getQuery().replaceAll(".*state=([^&]+).*", "$1");
        Browser victim = new Browser(port);
        var forced = victim.get("/api/auth/callback/google?code=new&state=" + state);
        assertEquals("/login?error=state_mismatch", forced.header("location"));

        // Only local redirects.
        Browser c = new Browser(port);
        var evil = googleLogin(c, "/api/auth/sign-in/social", Map.of("provider", "google", "callbackURL", "https://evil.example"), "new");
        assertEquals("/app", evil.header("location"));
        assertEquals(401, new Browser(port).post("/api/auth/link-social", Map.of("provider", "google")).status());
    }
}

package uz.eduai.auth;

import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.Base64;
import java.util.LinkedHashMap;
import java.util.Map;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpHeaders;
import org.springframework.http.ResponseCookie;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import uz.eduai.core.ApiException;
import uz.eduai.core.Db;
import uz.eduai.core.Ids;
import uz.eduai.core.Settings;
import uz.eduai.web.Client;

/**
 * "Sign in with Google" and "link Google to my account" (OAuth 2.0 with PKCE).
 * Google redirect URI to register: {SITE_URL}/api/auth/callback/google
 */
@RestController
@RequestMapping("/api/auth")
public class GoogleAuthController {

    private static final Logger log = LoggerFactory.getLogger(GoogleAuthController.class);
    private static final String STATE_COOKIE = "eduai_oauth_state";

    private final Db db;
    private final Sessions sessions;
    private final Settings settings;
    private final ObjectMapper json;
    private final HttpClient http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(10)).build();

    public GoogleAuthController(Db db, Sessions sessions, Settings settings, ObjectMapper json) {
        this.db = db;
        this.sessions = sessions;
        this.settings = settings;
        this.json = json;
    }

    @PostMapping("/sign-in/social")
    public Map<String, Object> signIn(@RequestBody Map<String, Object> body, HttpServletResponse res) {
        return start(body, null, res);
    }

    @PostMapping("/link-social")
    public Map<String, Object> link(AuthUser user, @RequestBody Map<String, Object> body, HttpServletResponse res) {
        return start(body, user.id(), res);
    }

    /** Remembers where to go afterwards and sends the browser to Google. */
    private Map<String, Object> start(Map<String, Object> body, String linkUserId, HttpServletResponse res) {
        if (!"google".equals(body.get("provider")) || !settings.googleEnabled()) {
            throw ApiException.code(404, "PROVIDER_NOT_FOUND", "Provider not found");
        }
        String state = Ids.token(24);
        String verifier = Ids.token(48);
        Map<String, Object> saved = new LinkedHashMap<>();
        saved.put("callbackURL", AuthController.localPath(AuthController.str(body.get("callbackURL")), "/app"));
        saved.put("errorCallbackURL", AuthController.localPath(AuthController.str(body.get("errorCallbackURL")), "/login"));
        saved.put("verifier", verifier);
        saved.put("link", linkUserId);
        try {
            db.update("""
                    INSERT INTO "verification" ("id", "identifier", "value", "expiresAt", "createdAt", "updatedAt")
                    VALUES (?, ?, ?, NOW() + interval '10 minutes', NOW(), NOW())""",
                    Ids.id(), "oauth:" + state, json.writeValueAsString(saved));
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
        // Ties the login to this browser, so nobody can finish it with someone else's link.
        res.addHeader("Set-Cookie", ResponseCookie.from(STATE_COOKIE, state).path("/api/auth").httpOnly(true)
                .secure(settings.secureCookies()).sameSite("Lax").maxAge(Duration.ofMinutes(10)).build().toString());

        String challenge = Base64.getUrlEncoder().withoutPadding()
                .encodeToString(Ids.sha256(verifier.getBytes(StandardCharsets.US_ASCII)));
        String url = settings.get("GOOGLE_AUTH_URL", "https://accounts.google.com/o/oauth2/v2/auth")
                + "?client_id=" + enc(settings.get("GOOGLE_CLIENT_ID"))
                + "&redirect_uri=" + enc(redirectUri())
                + "&response_type=code&scope=" + enc("openid email profile")
                + "&state=" + enc(state)
                + "&code_challenge=" + enc(challenge) + "&code_challenge_method=S256"
                + "&prompt=select_account";
        return Map.of("url", url, "redirect", true);
    }

    @GetMapping("/callback/google")
    public ResponseEntity<Void> callback(@RequestParam(required = false) String code,
                                         @RequestParam(required = false) String state,
                                         @RequestParam(required = false) String error,
                                         HttpServletRequest req, HttpServletResponse res) {
        res.addHeader("Set-Cookie", ResponseCookie.from(STATE_COOKIE, "").path("/api/auth").maxAge(0).build().toString());
        if (state == null || !state.equals(Client.cookie(req, STATE_COOKIE))) return redirect("/login?error=state_mismatch");

        Map<String, Object> row = db.row("""
                DELETE FROM "verification" WHERE "identifier" = ? AND "expiresAt" > NOW() RETURNING "value\"""", "oauth:" + state);
        if (row == null) return redirect("/login?error=state_mismatch");
        JsonNode saved;
        try {
            saved = json.readTree((String) row.get("value"));
        } catch (Exception e) {
            return redirect("/login?error=state_mismatch");
        }
        String success = saved.path("callbackURL").asText("/app");
        String failure = saved.path("errorCallbackURL").asText("/login");
        String linkUserId = saved.path("link").isTextual() ? saved.path("link").asText() : null;
        if (error != null || code == null) return redirect(withError(failure, "access_denied"));

        JsonNode profile;
        try {
            profile = fetchProfile(code, saved.path("verifier").asText());
        } catch (Exception e) {
            log.error("Google sign-in failed", e);
            return redirect(withError(failure, "oauth_failed"));
        }
        String googleId = profile.path("sub").asText("");
        String email = profile.path("email").asText("").toLowerCase();
        boolean verified = profile.path("email_verified").asBoolean(false);
        if (googleId.isEmpty() || email.isEmpty()) return redirect(withError(failure, "email_not_found"));

        Map<String, Object> linked = db.row(
                "SELECT \"userId\" FROM \"account\" WHERE \"providerId\" = 'google' AND \"accountId\" = ?", googleId);

        // ----- linking Google to the signed-in account -----
        if (linkUserId != null) {
            AuthUser current = sessions.current(req, res);
            if (current == null || !current.id().equals(linkUserId)) return redirect(withError(failure, "unauthorized"));
            if (linked != null) {
                return linked.get("userId").equals(linkUserId) ? redirect(success)
                        : redirect(withError(failure, "account_already_linked_to_different_user"));
            }
            if (!email.equals(current.email())) return redirect(withError(failure, "email_doesn't_match"));
            addGoogleAccount(linkUserId, googleId, verified);
            return redirect(success);
        }

        // ----- signing in -----
        String userId;
        if (linked != null) {
            userId = (String) linked.get("userId");
        } else {
            Map<String, Object> existing = db.row("SELECT \"id\", \"emailVerified\" FROM \"user\" WHERE \"email\" = ?", email);
            if (existing != null) {
                // An unverified email+password account could have been created by someone else
                // with this address: it must be linked from inside that account first.
                if (!verified || !Boolean.TRUE.equals(existing.get("emailVerified"))) {
                    return redirect(withError(failure, "account_not_linked"));
                }
                userId = (String) existing.get("id");
                addGoogleAccount(userId, googleId, true);
            } else {
                if (!verified) return redirect(withError(failure, "email_not_verified"));
                userId = Ids.id();
                String uid = userId;
                String name = profile.path("name").asText(email.split("@")[0]);
                String picture = profile.path("picture").isTextual() ? profile.path("picture").asText() : null;
                db.inTransaction(() -> {
                    Instant now = Instant.now();
                    db.update("""
                            INSERT INTO "user" ("id", "name", "email", "emailVerified", "image", "createdAt", "updatedAt")
                            VALUES (?, ?, ?, true, ?, ?, ?)""", uid, name.isBlank() ? "Foydalanuvchi" : name, email, picture,
                            Db.ts(now), Db.ts(now));
                    addGoogleAccount(uid, googleId, true);
                    return null;
                });
            }
        }
        sessions.start(userId, req, res);
        return redirect(success);
    }

    private void addGoogleAccount(String userId, String googleId, boolean verified) {
        db.update("""
                INSERT INTO "account" ("id", "accountId", "providerId", "userId", "scope", "createdAt", "updatedAt")
                VALUES (?, ?, 'google', ?, 'openid email profile', NOW(), NOW())""", Ids.id(), googleId, userId);
        if (verified) db.update("UPDATE \"user\" SET \"emailVerified\" = true, \"updatedAt\" = NOW() WHERE \"id\" = ?", userId);
    }

    /** Exchanges the code for a token, then asks Google who the user is. */
    private JsonNode fetchProfile(String code, String verifier) throws Exception {
        String form = "code=" + enc(code)
                + "&client_id=" + enc(settings.get("GOOGLE_CLIENT_ID"))
                + "&client_secret=" + enc(settings.get("GOOGLE_CLIENT_SECRET"))
                + "&redirect_uri=" + enc(redirectUri())
                + "&grant_type=authorization_code&code_verifier=" + enc(verifier);
        HttpResponse<String> token = http.send(HttpRequest.newBuilder(
                        URI.create(settings.get("GOOGLE_TOKEN_URL", "https://oauth2.googleapis.com/token")))
                .timeout(Duration.ofSeconds(15))
                .header("Content-Type", "application/x-www-form-urlencoded")
                .POST(HttpRequest.BodyPublishers.ofString(form)).build(), HttpResponse.BodyHandlers.ofString());
        if (token.statusCode() != 200) throw new IllegalStateException("token endpoint HTTP " + token.statusCode());
        String accessToken = json.readTree(token.body()).path("access_token").asText("");
        if (accessToken.isEmpty()) throw new IllegalStateException("no access token");

        HttpResponse<String> info = http.send(HttpRequest.newBuilder(
                        URI.create(settings.get("GOOGLE_USERINFO_URL", "https://openidconnect.googleapis.com/v1/userinfo")))
                .timeout(Duration.ofSeconds(15))
                .header("Authorization", "Bearer " + accessToken).GET().build(), HttpResponse.BodyHandlers.ofString());
        if (info.statusCode() != 200) throw new IllegalStateException("userinfo HTTP " + info.statusCode());
        return json.readTree(info.body());
    }

    private String redirectUri() {
        return settings.siteUrl() + "/api/auth/callback/google";
    }

    private static String withError(String url, String error) {
        return url + (url.contains("?") ? "&" : "?") + "error=" + enc(error);
    }

    private static ResponseEntity<Void> redirect(String location) {
        return ResponseEntity.status(302).header(HttpHeaders.LOCATION, location).build();
    }

    private static String enc(String value) {
        return URLEncoder.encode(value == null ? "" : value, StandardCharsets.UTF_8);
    }
}

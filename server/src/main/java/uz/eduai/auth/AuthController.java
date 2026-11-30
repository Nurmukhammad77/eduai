package uz.eduai.auth;

import java.net.URI;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Pattern;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import uz.eduai.core.ApiException;
import uz.eduai.core.Db;
import uz.eduai.core.Ids;
import uz.eduai.core.Settings;
import uz.eduai.web.Client;

/**
 * /api/auth/* — sign up, sign in, sessions, profile changes and password reset.
 * URLs, request bodies and answers match the old Better Auth server, so the
 * website's JavaScript works unchanged.
 */
@RestController
@RequestMapping("/api/auth")
public class AuthController {

    private static final Logger log = LoggerFactory.getLogger(AuthController.class);
    private static final Pattern EMAIL = Pattern.compile("^[^@\\s]+@[^@\\s]+\\.[^@\\s]+$");
    private static final int MIN_PASSWORD = 8, MAX_PASSWORD = 128;
    /** Compared against when the email is unknown, so both cases take the same time. */
    private static final String DUMMY_HASH = PasswordHasher.hash("not-a-real-password");

    private final Db db;
    private final Sessions sessions;
    private final RateLimiter limits;
    private final MailService mail;
    private final Settings settings;
    private final uz.eduai.notify.Notifications notifications;

    public AuthController(Db db, Sessions sessions, RateLimiter limits, MailService mail, Settings settings,
                          uz.eduai.notify.Notifications notifications) {
        this.db = db;
        this.sessions = sessions;
        this.limits = limits;
        this.mail = mail;
        this.settings = settings;
        this.notifications = notifications;
    }

    // ---------- sign up / sign in / out ----------

    @PostMapping("/sign-up/email")
    public Map<String, Object> signUp(@RequestBody Map<String, Object> body, HttpServletRequest req, HttpServletResponse res) {
        String email = str(body.get("email")).trim().toLowerCase();
        String name = str(body.get("name")).trim();
        String password = str(body.get("password"));
        if (!EMAIL.matcher(email).matches() || email.length() > 254) throw ApiException.code(400, "INVALID_EMAIL", "Invalid email");
        if (name.isEmpty() || name.length() > 100) throw ApiException.code(400, "INVALID_NAME", "Invalid name");
        checkPassword(password);
        // New email accounts: at most 5 per network per hour.
        limits.check("sign-up:" + Client.ip(req), 3600, 5);

        String userId = Ids.id();
        boolean created = db.inTransaction(() -> {
            if (db.row("SELECT 1 FROM \"user\" WHERE \"email\" = ?", email) != null) return false;
            Instant now = Instant.now();
            db.update("""
                    INSERT INTO "user" ("id", "name", "email", "emailVerified", "createdAt", "updatedAt")
                    VALUES (?, ?, ?, false, ?, ?)""", userId, name, email, Db.ts(now), Db.ts(now));
            insertAccount(userId, userId, "credential", PasswordHasher.hash(password));
            return true;
        });
        if (!created) throw ApiException.code(422, "USER_ALREADY_EXISTS", "User already exists. Use another email.");

        sendVerification(userId, email, name);
        sessions.start(userId, req, res);
        return Map.of("token", "", "user", loadUser(userId).toJson());
    }

    // ---------- email verification ----------

    /**
     * Sends the "confirm your email" link (24 hours). A verified email is what lets a password
     * account become the site owner (ADMIN_EMAILS) and lifts the per-network free-use limit.
     */
    private void sendVerification(String userId, String email, String name) {
        if (!mail.enabled()) return;
        String token = Ids.random(32);
        db.update("""
                INSERT INTO "verification" ("id", "identifier", "value", "expiresAt", "createdAt", "updatedAt")
                VALUES (?, ?, ?, NOW() + interval '24 hours', NOW(), NOW())""", Ids.id(), "verify-email:" + token, userId);
        String url = settings.siteUrl() + "/api/auth/verify-email?token=" + token;
        notifications.sendLater(MailService.verifyEmail(email, name, url));
    }

    @PostMapping("/send-verification-email")
    public Map<String, Object> resendVerification(AuthUser user) {
        if (user.emailVerified()) throw ApiException.code(400, "ALREADY_VERIFIED", "Email is already verified");
        if (!mail.enabled()) throw ApiException.code(400, "EMAIL_DISABLED", "Email is not set up");
        limits.check("verify-email:" + user.id(), 3600, 3);
        sendVerification(user.id(), user.email(), user.name());
        return Map.of("status", true);
    }

    /** The link in the email: marks the email verified, then shows the profile page. */
    @GetMapping("/verify-email")
    public ResponseEntity<Void> verifyEmail(@RequestParam(defaultValue = "") String token) {
        Map<String, Object> v = token.isEmpty() ? null : db.row("""
                DELETE FROM "verification" WHERE "identifier" = ? AND "expiresAt" > NOW() RETURNING "value\"""",
                "verify-email:" + token);
        if (v != null) {
            db.update("UPDATE \"user\" SET \"emailVerified\" = true, \"updatedAt\" = NOW() WHERE \"id\" = ?", v.get("value"));
        }
        return ResponseEntity.status(302).header(HttpHeaders.LOCATION, "/profile?verified=" + (v != null ? "1" : "0")).build();
    }

    @PostMapping("/sign-in/email")
    public Map<String, Object> signIn(@RequestBody Map<String, Object> body, HttpServletRequest req, HttpServletResponse res) {
        String email = str(body.get("email")).trim().toLowerCase();
        String password = str(body.get("password"));
        if (!EMAIL.matcher(email).matches()) throw ApiException.code(400, "INVALID_EMAIL", "Invalid email");
        limits.check("sign-in:" + Client.ip(req), 600, 30);
        limits.check("sign-in-email:" + email, 900, 10);

        Map<String, Object> row = db.row("""
                SELECT u."id", a."password" FROM "user" u
                LEFT JOIN "account" a ON a."userId" = u."id" AND a."providerId" = 'credential'
                WHERE u."email" = ?""", email);
        String hash = row == null ? null : (String) row.get("password");
        boolean ok = PasswordHasher.verify(hash == null ? DUMMY_HASH : hash, password) && hash != null;
        if (!ok) throw ApiException.code(401, "INVALID_EMAIL_OR_PASSWORD", "Invalid email or password");

        String userId = (String) row.get("id");
        sessions.start(userId, req, res);
        return Map.of("redirect", false, "token", "", "user", loadUser(userId).toJson());
    }

    @GetMapping("/get-session")
    public ResponseEntity<Object> getSession(HttpServletRequest req, HttpServletResponse res) {
        AuthUser user = sessions.current(req, res);
        if (user == null) return ResponseEntity.ok().contentType(MediaType.APPLICATION_JSON).body("null");
        Map<String, Object> session = new LinkedHashMap<>();
        session.put("id", user.sessionId());
        session.put("userId", user.id());
        return ResponseEntity.ok(Map.of("session", session, "user", user.toJson()));
    }

    @PostMapping("/sign-out")
    public Map<String, Object> signOut(HttpServletRequest req, HttpServletResponse res) {
        sessions.end(req, res);
        return Map.of("success", true);
    }

    // ---------- account ----------

    @GetMapping("/list-accounts")
    public List<Map<String, Object>> listAccounts(AuthUser user) {
        return db.rows("""
                SELECT "id", "providerId", "accountId", "userId", "createdAt", "updatedAt"
                FROM "account" WHERE "userId" = ? ORDER BY "createdAt\"""", user.id());
    }

    @PostMapping("/update-user")
    public Map<String, Object> updateUser(AuthUser user, @RequestBody Map<String, Object> body) {
        String name = str(body.get("name")).trim();
        if (name.length() < 2 || name.length() > 100) throw ApiException.code(400, "INVALID_NAME", "Invalid name");
        db.update("UPDATE \"user\" SET \"name\" = ?, \"updatedAt\" = NOW() WHERE \"id\" = ?", name, user.id());
        return Map.of("status", true);
    }

    @PostMapping("/change-password")
    public Map<String, Object> changePassword(AuthUser user, @RequestBody Map<String, Object> body, HttpServletRequest req) {
        String current = str(body.get("currentPassword"));
        String next = str(body.get("newPassword"));
        checkPassword(next);
        limits.check("change-password:" + user.id(), 900, 10);
        Map<String, Object> account = db.row(
                "SELECT \"id\", \"password\" FROM \"account\" WHERE \"userId\" = ? AND \"providerId\" = 'credential'", user.id());
        if (account == null) throw ApiException.code(400, "CREDENTIAL_ACCOUNT_NOT_FOUND", "No password is set for this account");
        if (!PasswordHasher.verify((String) account.get("password"), current)) {
            throw ApiException.code(400, "INVALID_PASSWORD", "Invalid password");
        }
        db.update("UPDATE \"account\" SET \"password\" = ?, \"updatedAt\" = NOW() WHERE \"id\" = ?",
                PasswordHasher.hash(next), account.get("id"));
        if (Boolean.TRUE.equals(body.get("revokeOtherSessions"))) sessions.endAll(user.id(), user.sessionId());
        return Map.of("token", "", "user", user.toJson());
    }

    // ---------- forgot password ----------

    @PostMapping("/request-password-reset")
    public Map<String, Object> requestReset(@RequestBody Map<String, Object> body, HttpServletRequest req) {
        if (!mail.enabled()) throw ApiException.code(400, "RESET_PASSWORD_DISABLED", "Password reset is not enabled");
        String email = str(body.get("email")).trim().toLowerCase();
        limits.check("reset-request:" + Client.ip(req), 900, 3);
        String redirectTo = localPath(str(body.get("redirectTo")), "/reset");

        Map<String, Object> user = db.row("SELECT \"id\", \"name\" FROM \"user\" WHERE \"email\" = ?", email);
        if (user != null) {
            String token = Ids.random(24);
            db.update("""
                    INSERT INTO "verification" ("id", "identifier", "value", "expiresAt", "createdAt", "updatedAt")
                    VALUES (?, ?, ?, NOW() + interval '1 hour', NOW(), NOW())""",
                    Ids.id(), "reset-password:" + token, user.get("id"));
            String url = settings.siteUrl() + "/api/auth/reset-password/" + token
                    + "?callbackURL=" + URLEncoder.encode(redirectTo, StandardCharsets.UTF_8);
            try {
                mail.send(MailService.resetPassword(email, (String) user.get("name"), url));
            } catch (Exception e) {
                // Same answer either way, so the page never reveals whether an account exists.
                log.error("Password reset email failed", e);
            }
        }
        return Map.of("status", true, "message", "If this email exists in our system, check your email for the reset link");
    }

    /** The link in the email: checks the token and sends the browser to the "new password" page. */
    @GetMapping("/reset-password/{token}")
    public ResponseEntity<Void> resetLink(@PathVariable String token, @RequestParam(defaultValue = "/reset") String callbackURL) {
        String target = localPath(callbackURL, "/reset");
        Map<String, Object> found = db.row("""
                SELECT 1 FROM "verification" WHERE "identifier" = ? AND "expiresAt" > NOW()""", "reset-password:" + token);
        String location = target + (target.contains("?") ? "&" : "?")
                + (found == null ? "error=INVALID_TOKEN" : "token=" + URLEncoder.encode(token, StandardCharsets.UTF_8));
        return ResponseEntity.status(302).header(HttpHeaders.LOCATION, location).build();
    }

    @PostMapping("/reset-password")
    public Map<String, Object> resetPassword(@RequestBody Map<String, Object> body, HttpServletRequest req) {
        String token = str(body.get("token"));
        String password = str(body.get("newPassword"));
        checkPassword(password);
        limits.check("reset-password:" + Client.ip(req), 900, 10);
        String userId = db.inTransaction(() -> {
            Map<String, Object> v = db.row("""
                    DELETE FROM "verification" WHERE "identifier" = ? AND "expiresAt" > NOW()
                    RETURNING "value\"""", "reset-password:" + token);
            if (v == null) return null;
            String id = (String) v.get("value");
            String hash = PasswordHasher.hash(password);
            int updated = db.update("""
                    UPDATE "account" SET "password" = ?, "updatedAt" = NOW()
                    WHERE "userId" = ? AND "providerId" = 'credential'""", hash, id);
            if (updated == 0) insertAccount(Ids.id(), id, "credential", hash, id);
            return id;
        });
        if (userId == null) throw ApiException.code(400, "INVALID_TOKEN", "Invalid token");
        sessions.endAll(userId, null); // whoever knew the old password is signed out
        return Map.of("status", true);
    }

    // ---------- helpers ----------

    private void checkPassword(String password) {
        if (password.length() < MIN_PASSWORD) throw ApiException.code(400, "PASSWORD_TOO_SHORT", "Password too short");
        if (password.length() > MAX_PASSWORD) throw ApiException.code(400, "PASSWORD_TOO_LONG", "Password too long");
    }

    AuthUser loadUser(String userId) {
        Map<String, Object> row = db.row("""
                SELECT "id", "name", "email", "emailVerified", "image", "createdAt", "updatedAt"
                FROM "user" WHERE "id" = ?""", userId);
        return AuthUser.from(row, null);
    }

    private void insertAccount(String accountId, String userId, String provider, String passwordHash) {
        insertAccount(Ids.id(), userId, provider, passwordHash, accountId);
    }

    private void insertAccount(String id, String userId, String provider, String passwordHash, String accountId) {
        db.update("""
                INSERT INTO "account" ("id", "accountId", "providerId", "userId", "password", "createdAt", "updatedAt")
                VALUES (?, ?, ?, ?, ?, NOW(), NOW())""", id, accountId, provider, userId, passwordHash);
    }

    static String str(Object value) {
        return value instanceof String s ? s : "";
    }

    /** Only paths on this site ("/app"), never another site ("//evil.com", "https://..."). */
    static String localPath(String path, String fallback) {
        if (path == null || !path.startsWith("/") || path.startsWith("//") || path.startsWith("/\\")) return fallback;
        try {
            URI uri = URI.create(path);
            return uri.getHost() == null ? path : fallback;
        } catch (IllegalArgumentException e) {
            return fallback;
        }
    }
}

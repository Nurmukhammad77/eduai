package uz.eduai.auth;

import java.time.Duration;
import java.time.Instant;
import java.util.Map;

import org.springframework.http.ResponseCookie;
import org.springframework.stereotype.Component;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import uz.eduai.core.Db;
import uz.eduai.core.Ids;
import uz.eduai.core.Settings;
import uz.eduai.web.Client;

/**
 * Sign-in sessions: a random token in an HttpOnly cookie; the database keeps only
 * its SHA-256, so a database leak does not leak working sessions.
 */
@Component
public class Sessions {

    public static final String COOKIE = "eduai_session";
    static final Duration LIFETIME = Duration.ofDays(30);
    private static final Duration REFRESH_AFTER = Duration.ofDays(1);
    private static final String ATTR = Sessions.class.getName();
    private static final Object NONE = new Object();

    private final Db db;
    private final Settings settings;

    public Sessions(Db db, Settings settings) {
        this.db = db;
        this.settings = settings;
    }

    /** Starts a session for the user and sets the cookie. */
    public void start(String userId, HttpServletRequest req, HttpServletResponse res) {
        String token = Ids.token(32);
        Instant now = Instant.now();
        String agent = req.getHeader("User-Agent");
        db.update("""
                INSERT INTO "session" ("id", "expiresAt", "token", "createdAt", "updatedAt", "ipAddress", "userAgent", "userId")
                VALUES (?, ?, ?, ?, ?, ?, ?, ?)""",
                Ids.id(), Db.ts(now.plus(LIFETIME)), Ids.sha256Hex(token), Db.ts(now), Db.ts(now),
                Client.ip(req), agent == null ? null : agent.substring(0, Math.min(agent.length(), 300)), userId);
        setCookie(res, token, LIFETIME);
        req.removeAttribute(ATTR);
    }

    /** The signed-in user, or null. Sessions in active use are extended to 30 days. */
    public AuthUser current(HttpServletRequest req, HttpServletResponse res) {
        Object cached = req.getAttribute(ATTR);
        if (cached != null) return cached == NONE ? null : (AuthUser) cached;

        AuthUser user = null;
        String token = Client.cookie(req, COOKIE);
        if (token != null && !token.isBlank() && token.length() < 200) {
            Map<String, Object> row = db.row("""
                    SELECT s."id" AS "sessionId", s."expiresAt", s."updatedAt" AS "sessionUpdatedAt",
                           u."id", u."name", u."email", u."emailVerified", u."image", u."createdAt", u."updatedAt"
                    FROM "session" s JOIN "user" u ON u."id" = s."userId"
                    WHERE s."token" = ? AND s."expiresAt" > NOW()""", Ids.sha256Hex(token));
            if (row != null) {
                String sessionId = (String) row.get("sessionId");
                user = AuthUser.from(row, sessionId);
                Instant updated = (Instant) row.get("sessionUpdatedAt");
                if (res != null && updated.isBefore(Instant.now().minus(REFRESH_AFTER))) {
                    Instant now = Instant.now();
                    db.update("UPDATE \"session\" SET \"expiresAt\" = ?, \"updatedAt\" = ? WHERE \"id\" = ?",
                            Db.ts(now.plus(LIFETIME)), Db.ts(now), sessionId);
                    setCookie(res, token, LIFETIME);
                }
            }
        }
        req.setAttribute(ATTR, user == null ? NONE : user);
        return user;
    }

    public void end(HttpServletRequest req, HttpServletResponse res) {
        String token = Client.cookie(req, COOKIE);
        if (token != null) db.update("DELETE FROM \"session\" WHERE \"token\" = ?", Ids.sha256Hex(token));
        setCookie(res, "", Duration.ZERO);
        req.setAttribute(ATTR, NONE);
    }

    /** Signs the user out everywhere, except (optionally) the given session. */
    public void endAll(String userId, String exceptSessionId) {
        db.update("DELETE FROM \"session\" WHERE \"userId\" = ? AND \"id\" IS DISTINCT FROM ?", userId, exceptSessionId);
    }

    private void setCookie(HttpServletResponse res, String value, Duration maxAge) {
        ResponseCookie cookie = ResponseCookie.from(COOKIE, value).path("/").httpOnly(true)
                .secure(settings.secureCookies()).sameSite("Lax").maxAge(maxAge).build();
        res.addHeader("Set-Cookie", cookie.toString());
    }
}

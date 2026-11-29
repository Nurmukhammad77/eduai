package uz.eduai.auth;

import org.springframework.stereotype.Component;

import uz.eduai.core.ApiException;
import uz.eduai.core.Db;
import uz.eduai.core.Ids;

/**
 * Request limits kept in Postgres ("rateLimit" table), so they hold across
 * restarts and several server instances. Fixed window that starts at the first request.
 */
@Component
public class RateLimiter {

    private final Db db;

    public RateLimiter(Db db) {
        this.db = db;
    }

    /** Throws 429 {"code": "TOO_MANY_REQUESTS"} when the key has used up its window. */
    public void check(String key, int windowSeconds, int max) {
        long now = System.currentTimeMillis();
        long windowStart = now - windowSeconds * 1000L;
        Integer count = db.jdbc.queryForObject("""
                INSERT INTO "rateLimit" ("id", "key", "count", "lastRequest") VALUES (?, ?, 1, ?)
                ON CONFLICT ("key") DO UPDATE SET
                  "count" = CASE WHEN "rateLimit"."lastRequest" < ? THEN 1 ELSE "rateLimit"."count" + 1 END,
                  "lastRequest" = CASE WHEN "rateLimit"."lastRequest" < ? THEN ? ELSE "rateLimit"."lastRequest" END
                RETURNING "count\"""", Integer.class, Ids.id(), key, now, windowStart, windowStart, now);
        if (count != null && count > max) {
            throw ApiException.code(429, "TOO_MANY_REQUESTS", "Too many requests. Please try again later.");
        }
    }
}

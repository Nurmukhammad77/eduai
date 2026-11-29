package uz.eduai.ai;

import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.Map;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import uz.eduai.core.Db;
import uz.eduai.core.Settings;

/**
 * AI-use accounting shared by every AI feature.
 * Free plan: 3 AI requests in total. Pro: up to PRO_DAILY_LIMIT per day (Tashkent time)
 * while user_plans.pro_until is in the future.
 * Free-plan guards against account farming:
 *  - one browser (device cookie) gets FREE_DEVICE_LIMIT free uses in total;
 *  - unverified email accounts share FREE_IP_DAILY free uses per network per day;
 *  - all free users together get at most FREE_GLOBAL_DAILY uses per day.
 */
@Service
public class UsageService {

    private static final Logger log = LoggerFactory.getLogger(UsageService.class);
    static final String DAY_START = "(date_trunc('day', NOW() AT TIME ZONE 'Asia/Tashkent') AT TIME ZONE 'Asia/Tashkent')";

    private static final String USAGE_SQL = """
            SELECT
              (SELECT count(*)::int FROM ai_usage WHERE user_id = ?) AS used,
              (SELECT count(*)::int FROM ai_usage WHERE user_id = ? AND created_at >= %s) AS today,
              COALESCE((SELECT CASE WHEN pro_until > NOW() THEN 'pro' ELSE 'free' END
                        FROM user_plans WHERE user_id = ?), 'free') AS plan,
              (SELECT pro_until FROM user_plans WHERE user_id = ?) AS pro_until""".formatted(DAY_START);

    private static final String FREE_GUARD_SQL = """
            SELECT
              (SELECT count(*)::int FROM ai_usage WHERE free AND ?::text IS NOT NULL AND device_id = ?) AS device_used,
              (SELECT count(*)::int FROM ai_usage
                WHERE free AND unverified AND ?::text IS NOT NULL AND ip = ? AND created_at >= %1$s) AS ip_today,
              (SELECT count(*)::int FROM ai_usage WHERE free AND created_at >= %1$s) AS global_today,
              COALESCE((SELECT "emailVerified" FROM "user" WHERE id = ?), false) AS verified""".formatted(DAY_START);

    public record Reservation(boolean allowed, Long id, String reason, Map<String, Object> usage) {}

    private final Db db;
    private final Settings settings;

    public UsageService(Db db, Settings settings) {
        this.db = db;
        this.settings = settings;
    }

    public Map<String, Object> summary(String plan, int used, Instant proUntil, int today) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("plan", plan);
        m.put("used", used);
        if ("pro".equals(plan)) {
            int limit = settings.proDailyLimit();
            m.put("limit", null);
            m.put("remaining", null);
            m.put("pro_until", proUntil);
            m.put("today", today);
            m.put("daily_limit", limit);
            m.put("daily_remaining", Math.max(0, limit - today));
        } else {
            m.put("limit", Settings.FREE_LIMIT);
            m.put("remaining", Math.max(0, Settings.FREE_LIMIT - used));
            m.put("pro_until", null);
        }
        return m;
    }

    private Map<String, Object> usageRow(String userId) {
        return db.row(USAGE_SQL, userId, userId, userId, userId);
    }

    public Map<String, Object> read(String userId) {
        Map<String, Object> r = usageRow(userId);
        return summary((String) r.get("plan"), Db.toInt(r.get("used")), (Instant) r.get("pro_until"), Db.toInt(r.get("today")));
    }

    /**
     * Reserves one use before calling the model. A per-user advisory lock makes parallel
     * requests queue up; free uses also take one shared lock so the device, network and
     * daily ceilings hold too.
     */
    public Reservation reserve(String userId, String feature, String device, String ip) {
        return db.inTransaction(() -> {
            db.lock(userId);
            Map<String, Object> r = usageRow(userId);
            String plan = (String) r.get("plan");
            int used = Db.toInt(r.get("used"));
            int today = Db.toInt(r.get("today"));
            Instant proUntil = (Instant) r.get("pro_until");
            Map<String, Object> usage = summary(plan, used, proUntil, today);
            boolean free = !"pro".equals(plan);

            if (free && used >= Settings.FREE_LIMIT) return deny("limit_reached", usage);
            if (!free && today >= settings.proDailyLimit()) return deny("daily_limit", usage);

            boolean unverified = false;
            if (free) {
                db.lock("eduai-free-plan");
                Map<String, Object> g = db.row(FREE_GUARD_SQL, device, device, ip, ip, userId);
                unverified = !Boolean.TRUE.equals(g.get("verified"));
                if (Db.toInt(g.get("global_today")) >= settings.freeGlobalDaily()) return deny("free_busy", usage);
                if (device != null && Db.toInt(g.get("device_used")) >= settings.freeDeviceLimit()) return deny("device_limit", usage);
                if (unverified && ip != null && Db.toInt(g.get("ip_today")) >= settings.freeIpDaily()) return deny("network_limit", usage);
            }
            Long id = db.jdbc.queryForObject("""
                    INSERT INTO ai_usage (user_id, feature, free, unverified, device_id, ip)
                    VALUES (?, ?, ?, ?, ?, ?) RETURNING id""", Long.class, userId, feature, free, unverified, device, ip);
            return new Reservation(true, id, null, summary(plan, used + 1, proUntil, today + 1));
        });
    }

    private Reservation deny(String reason, Map<String, Object> usage) {
        // Nothing was written, so ending the transaction normally is enough.
        return new Reservation(false, null, reason, usage);
    }

    /** Gives a use back when the AI request failed, so failures never cost the student. */
    public void refund(Long id) {
        try {
            db.update("DELETE FROM ai_usage WHERE id = ?", id);
        } catch (Exception e) {
            log.error("refund failed", e);
        }
    }
}

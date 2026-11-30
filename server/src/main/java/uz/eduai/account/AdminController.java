package uz.eduai.account;

import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.Map;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

import uz.eduai.auth.AuthUser;
import uz.eduai.core.ApiException;
import uz.eduai.core.Db;
import uz.eduai.core.Settings;

/**
 * /api/admin/summary — the owner's overview: users, AI use, payments, contact messages,
 * database size. Only for emails listed in ADMIN_EMAILS, and only when that email is
 * verified (signed in with Google): anyone can register an unverified email with a password.
 * Everyone else gets 404, so the page does not even reveal that it exists.
 */
@RestController
public class AdminController {

    private final Db db;
    private final Settings settings;

    public AdminController(Db db, Settings settings) {
        this.db = db;
        this.settings = settings;
    }

    @GetMapping("/api/admin/summary")
    public Map<String, Object> summary(AuthUser user) {
        requireAdmin(user);
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("totals", db.row("""
                SELECT
                  (SELECT count(*)::int FROM "user") AS users,
                  (SELECT count(*)::int FROM "user" WHERE "createdAt" >= NOW() - interval '7 days') AS users_7d,
                  (SELECT count(*)::int FROM user_plans WHERE pro_until > NOW()) AS pro_active,
                  (SELECT count(*)::int FROM ai_usage WHERE created_at >= %1$s) AS ai_today,
                  (SELECT count(*)::int FROM ai_usage WHERE created_at >= NOW() - interval '7 days') AS ai_7d,
                  (SELECT count(*)::int FROM payments WHERE status = 'paid') AS payments_paid,
                  (SELECT COALESCE(sum(amount), 0)::bigint FROM payments WHERE status = 'paid') AS revenue_uzs,
                  (SELECT count(*)::int FROM contact_messages) AS messages,
                  (SELECT COALESCE(sum(views), 0)::int FROM page_views WHERE day = (NOW() AT TIME ZONE 'Asia/Tashkent')::date) AS views_today,
                  (SELECT COALESCE(sum(views), 0)::int FROM page_views WHERE day > (NOW() AT TIME ZONE 'Asia/Tashkent')::date - 7) AS views_7d,
                  (SELECT count(*)::int FROM documents) AS documents,
                  (SELECT COALESCE(sum(octet_length(data)), 0)::bigint FROM document_files) AS file_bytes,
                  pg_database_size(current_database())::bigint AS database_bytes""".formatted(DAY_START)));
        out.put("users", db.rows("""
                SELECT u."name", u."email", u."emailVerified" AS verified, u."createdAt" AS created_at,
                       CASE WHEN p.pro_until > NOW() THEN 'pro' ELSE 'free' END AS plan, p.pro_until,
                       (SELECT count(*)::int FROM ai_usage a WHERE a.user_id = u."id") AS ai_uses
                FROM "user" u LEFT JOIN user_plans p ON p.user_id = u."id"
                ORDER BY u."createdAt" DESC LIMIT 50"""));
        out.put("payments", db.rows("""
                SELECT p.id, COALESCE(u."email", '(o''chirilgan hisob)') AS email, p.provider, p.amount, p.status, p.created_at, p.paid_at
                FROM payments p LEFT JOIN "user" u ON u."id" = p.user_id
                WHERE p.status <> 'created'
                ORDER BY p.created_at DESC LIMIT 50"""));
        out.put("messages", db.rows("""
                SELECT created_at, name, contact, plan, message
                FROM contact_messages ORDER BY created_at DESC LIMIT 50"""));
        out.put("views_by_day", db.rows("""
                SELECT to_char(day, 'YYYY-MM-DD') AS day, sum(views)::int AS views,
                       (SELECT count(*)::int FROM "user" u
                        WHERE (u."createdAt" AT TIME ZONE 'Asia/Tashkent')::date = page_views.day) AS signups
                FROM page_views WHERE day > (NOW() AT TIME ZONE 'Asia/Tashkent')::date - 14
                GROUP BY day ORDER BY day"""));
        out.put("top_pages", db.rows("""
                SELECT path, sum(views)::int AS views FROM page_views
                WHERE day > (NOW() AT TIME ZONE 'Asia/Tashkent')::date - 7
                GROUP BY path ORDER BY views DESC LIMIT 10"""));
        out.put("ai_by_day", db.rows("""
                SELECT to_char((created_at AT TIME ZONE 'Asia/Tashkent')::date, 'YYYY-MM-DD') AS day, count(*)::int AS uses
                FROM ai_usage WHERE created_at >= NOW() - interval '14 days'
                GROUP BY 1 ORDER BY 1"""));
        return out;
    }

    private static final String DAY_START = "(date_trunc('day', NOW() AT TIME ZONE 'Asia/Tashkent') AT TIME ZONE 'Asia/Tashkent')";

    private void requireAdmin(AuthUser user) {
        String list = settings.get("ADMIN_EMAILS");
        boolean listed = list != null && Arrays.stream(list.split(","))
                .map(e -> e.trim().toLowerCase()).anyMatch(e -> e.equals(user.email()));
        if (!listed || !user.emailVerified()) throw ApiException.error(404, "not_found");
    }
}

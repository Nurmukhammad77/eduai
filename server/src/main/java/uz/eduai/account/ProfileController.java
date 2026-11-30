package uz.eduai.account;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

import uz.eduai.ai.UsageService;
import uz.eduai.auth.AuthUser;
import uz.eduai.core.Db;

/** /api/profile  GET -> account, subscription (Pro dates), payment history, activity counts. */
@RestController
public class ProfileController {

    private final Db db;
    private final UsageService usage;

    public ProfileController(Db db, UsageService usage) {
        this.db = db;
        this.usage = usage;
    }

    @GetMapping("/api/profile")
    public Map<String, Object> profile(AuthUser user) {
        String uid = user.id();
        Map<String, Object> current = usage.read(uid);

        Set<String> methods = new LinkedHashSet<>();
        for (Map<String, Object> a : db.rows("SELECT \"providerId\" AS provider FROM \"account\" WHERE \"userId\" = ?", uid)) {
            String p = (String) a.get("provider");
            methods.add("credential".equals(p) ? "password" : p);
        }
        Map<String, Object> plan = db.row("SELECT pro_until FROM user_plans WHERE user_id = ?", uid);
        List<Map<String, Object>> payments = db.rows("""
                SELECT id, provider, amount, days, status, created_at, paid_at
                FROM payments WHERE user_id = ? AND status <> 'created'
                ORDER BY created_at DESC LIMIT 50""", uid);
        Map<String, Object> lastPaid = payments.stream().filter(p -> "paid".equals(p.get("status"))).findFirst().orElse(null);
        Map<String, Object> counts = db.row("""
                SELECT
                  (SELECT count(*)::int FROM conversations WHERE user_id = ?) AS conversations,
                  (SELECT count(*)::int FROM documents WHERE user_id = ?) AS documents,
                  (SELECT count(*)::int FROM quiz_results WHERE user_id = ?) AS tests,
                  (SELECT count(*)::int FROM cards WHERE user_id = ?) AS cards,
                  (SELECT count(*)::int FROM ai_usage WHERE user_id = ?) AS ai_requests""", uid, uid, uid, uid, uid);

        Map<String, Object> u = new LinkedHashMap<>();
        u.put("name", user.name());
        u.put("email", user.email());
        u.put("image", user.image());
        u.put("created_at", user.createdAt());
        u.put("email_verified", user.emailVerified());

        Map<String, Object> subscription = new LinkedHashMap<>();
        subscription.put("plan", current.get("plan"));
        subscription.put("pro_until", plan == null ? null : plan.get("pro_until")); // may be in the past = expired
        if (lastPaid == null) {
            subscription.put("last_payment", null);
        } else {
            Map<String, Object> lp = new LinkedHashMap<>();
            lp.put("paid_at", lastPaid.get("paid_at"));
            lp.put("provider", lastPaid.get("provider"));
            lp.put("amount", lastPaid.get("amount"));
            lp.put("days", lastPaid.get("days"));
            subscription.put("last_payment", lp);
        }

        Map<String, Object> out = new LinkedHashMap<>();
        out.put("user", u);
        out.put("login_methods", new ArrayList<>(methods));
        out.put("subscription", subscription);
        out.put("usage", current);
        out.put("payments", payments);
        out.put("counts", counts);
        return out;
    }
}

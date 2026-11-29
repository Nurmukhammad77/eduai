package uz.eduai.account;

import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

import uz.eduai.ai.UsageService;
import uz.eduai.auth.AuthUser;
import uz.eduai.core.Db;

/** /api/progress  GET -> the student's study statistics (no AI use). */
@RestController
public class ProgressController {

    private static final ZoneId TZ = ZoneId.of("Asia/Tashkent");

    private final Db db;
    private final UsageService usage;

    public ProgressController(Db db, UsageService usage) {
        this.db = db;
        this.usage = usage;
    }

    @GetMapping("/api/progress")
    public Map<String, Object> progress(AuthUser user) {
        String uid = user.id();
        Map<String, Object> byFeature = new LinkedHashMap<>();
        for (Map<String, Object> r : db.rows("SELECT feature, count(*)::int AS count FROM ai_usage WHERE user_id = ? GROUP BY feature", uid)) {
            byFeature.put((String) r.get("feature"), r.get("count"));
        }
        Map<String, Object> quizTotals = new LinkedHashMap<>(db.row("""
                SELECT count(*)::int AS tests,
                       COALESCE(round(avg(score * 100.0 / total))::int, 0) AS avg_percent,
                       COALESCE(sum(total), 0)::int AS questions
                FROM quiz_results WHERE user_id = ?""", uid));
        quizTotals.put("recent", db.rows("""
                SELECT topic, score, total, created_at FROM quiz_results
                WHERE user_id = ? ORDER BY created_at DESC LIMIT 8""", uid));

        List<Map<String, Object>> topics = db.rows("""
                SELECT topic, count(*)::int AS tests, round(avg(score * 100.0 / total))::int AS percent
                FROM quiz_results WHERE user_id = ? GROUP BY topic ORDER BY percent DESC""", uid);
        List<Map<String, Object>> strong = new ArrayList<>(), weak = new ArrayList<>();
        for (Map<String, Object> t : topics) {
            int p = Db.toInt(t.get("percent"));
            if (p >= 80) strong.add(t);
            if (p < 60) weak.add(0, t); // weakest first
        }

        Map<String, Object> cards = db.row("""
                SELECT count(*)::int AS total,
                       (count(*) FILTER (WHERE due_at <= NOW()))::int AS due,
                       (count(*) FILTER (WHERE interval_days >= 7))::int AS learned,
                       (SELECT count(*)::int FROM card_reviews WHERE user_id = ?) AS reviews
                FROM cards WHERE user_id = ?""", uid, uid);

        List<Map<String, Object>> days = db.rows("""
                SELECT to_char(day, 'YYYY-MM-DD') AS day, count(*)::int AS actions FROM (
                  SELECT (created_at AT TIME ZONE 'Asia/Tashkent')::date AS day FROM ai_usage WHERE user_id = ?
                  UNION ALL
                  SELECT (created_at AT TIME ZONE 'Asia/Tashkent')::date FROM quiz_results WHERE user_id = ?
                  UNION ALL
                  SELECT (created_at AT TIME ZONE 'Asia/Tashkent')::date FROM card_reviews WHERE user_id = ?
                ) a
                WHERE day > (NOW() AT TIME ZONE 'Asia/Tashkent')::date - 60
                GROUP BY day ORDER BY day""", uid, uid, uid);

        Map<String, Integer> counts = new HashMap<>();
        for (Map<String, Object> d : days) counts.put((String) d.get("day"), Db.toInt(d.get("actions")));

        // Consecutive active days ending today (or yesterday, so the streak survives until tonight).
        LocalDate today = LocalDate.now(TZ);
        LocalDate cursor = counts.containsKey(today.toString()) ? today : today.minusDays(1);
        int streak = 0;
        while (counts.containsKey(cursor.toString())) {
            streak++;
            cursor = cursor.minusDays(1);
        }
        List<Map<String, Object>> last14 = new ArrayList<>();
        for (int i = 13; i >= 0; i--) {
            String day = today.minusDays(i).toString();
            last14.add(Map.of("day", day, "actions", counts.getOrDefault(day, 0)));
        }
        long active30 = counts.keySet().stream().filter(d -> !LocalDate.parse(d).isBefore(today.minusDays(30))).count();

        Map<String, Object> out = new LinkedHashMap<>();
        out.put("usage", usage.read(uid));
        out.put("ai_by_feature", byFeature);
        out.put("quizzes", quizTotals);
        out.put("topics", Map.of("strong", strong, "weak", weak));
        out.put("cards", cards);
        out.put("activity", Map.of("streak", streak, "active_days_30", active30, "last14", last14));
        return out;
    }
}

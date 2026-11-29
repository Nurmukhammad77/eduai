// /api/progress  GET -> the student's study statistics (no AI use)
import { db } from "../lib/auth.mjs";
import { json, requireUser } from "../lib/ai.mjs";
import { readUsage } from "../lib/usage.mjs";

const TZ = "Asia/Tashkent";

export default async (req) => {
  const { user, error } = await requireUser(req);
  if (error) return error;
  if (req.method !== "GET") return json(405, { error: "method_not_allowed" });
  const uid = user.id;

  const [usage, byFeature, [quizTotals], recentQuizzes, topics, [cardTotals], days] = await Promise.all([
    readUsage(uid),
    db.sql`SELECT feature, count(*)::int AS count FROM ai_usage WHERE user_id = ${uid} GROUP BY feature`,
    db.sql`SELECT count(*)::int AS tests,
                  COALESCE(round(avg(score * 100.0 / total))::int, 0) AS avg_percent,
                  COALESCE(sum(total), 0)::int AS questions
           FROM quiz_results WHERE user_id = ${uid}`,
    db.sql`SELECT topic, score, total, created_at FROM quiz_results
           WHERE user_id = ${uid} ORDER BY created_at DESC LIMIT 8`,
    db.sql`SELECT topic, count(*)::int AS tests, round(avg(score * 100.0 / total))::int AS percent
           FROM quiz_results WHERE user_id = ${uid} GROUP BY topic ORDER BY percent DESC`,
    db.sql`SELECT count(*)::int AS total,
                  count(*) FILTER (WHERE due_at <= NOW())::int AS due,
                  count(*) FILTER (WHERE interval_days >= 7)::int AS learned,
                  (SELECT count(*)::int FROM card_reviews WHERE user_id = ${uid}) AS reviews
           FROM cards WHERE user_id = ${uid}`,
    db.sql`SELECT to_char(day, 'YYYY-MM-DD') AS day, count(*)::int AS actions FROM (
             SELECT (created_at AT TIME ZONE ${TZ})::date AS day FROM ai_usage WHERE user_id = ${uid}
             UNION ALL
             SELECT (created_at AT TIME ZONE ${TZ})::date FROM quiz_results WHERE user_id = ${uid}
             UNION ALL
             SELECT (created_at AT TIME ZONE ${TZ})::date FROM card_reviews WHERE user_id = ${uid}
           ) a
           WHERE day > (NOW() AT TIME ZONE ${TZ})::date - 60
           GROUP BY day ORDER BY day`,
  ]);

  // Consecutive active days ending today (or yesterday, so the streak survives until tonight).
  const active = new Set(days.map((d) => d.day));
  const today = new Date(new Date().toLocaleString("en-US", { timeZone: TZ }));
  const key = (d) => d.toISOString().slice(0, 10);
  const cursor = new Date(Date.UTC(today.getFullYear(), today.getMonth(), today.getDate()));
  if (!active.has(key(cursor))) cursor.setUTCDate(cursor.getUTCDate() - 1);
  let streak = 0;
  while (active.has(key(cursor))) {
    streak += 1;
    cursor.setUTCDate(cursor.getUTCDate() - 1);
  }

  const last14 = [];
  const start = new Date(Date.UTC(today.getFullYear(), today.getMonth(), today.getDate()));
  const counts = Object.fromEntries(days.map((d) => [d.day, d.actions]));
  for (let i = 13; i >= 0; i -= 1) {
    const d = new Date(start);
    d.setUTCDate(d.getUTCDate() - i);
    last14.push({ day: key(d), actions: counts[key(d)] || 0 });
  }

  return json(200, {
    usage,
    ai_by_feature: Object.fromEntries(byFeature.map((r) => [r.feature, r.count])),
    quizzes: { ...quizTotals, recent: recentQuizzes },
    topics: {
      strong: topics.filter((t) => t.percent >= 80),
      weak: topics.filter((t) => t.percent < 60).reverse(),
    },
    cards: cardTotals,
    activity: {
      streak,
      active_days_30: days.filter((d) => Date.now() - Date.parse(d.day) <= 30 * 86400000).length,
      last14,
    },
  });
};

export const config = { path: "/api/progress" };

// /api/profile  GET -> account, subscription (Pro dates), payment history, activity counts
import { db } from "../lib/auth.mjs";
import { json, requireUser } from "../lib/ai.mjs";
import { readUsage } from "../lib/usage.mjs";

export default async (req) => {
  const { user, error } = await requireUser(req);
  if (error) return error;
  if (req.method !== "GET") return json(405, { error: "method_not_allowed" });
  const uid = user.id;

  const [usage, accounts, [plan], payments, [counts]] = await Promise.all([
    readUsage(uid),
    db.sql`SELECT "providerId" AS provider FROM account WHERE "userId" = ${uid}`,
    db.sql`SELECT pro_until FROM user_plans WHERE user_id = ${uid}`,
    db.sql`SELECT id, provider, amount, days, status, created_at, paid_at
           FROM payments WHERE user_id = ${uid} AND status <> 'created'
           ORDER BY created_at DESC LIMIT 50`,
    db.sql`SELECT
             (SELECT count(*)::int FROM conversations WHERE user_id = ${uid}) AS conversations,
             (SELECT count(*)::int FROM documents WHERE user_id = ${uid}) AS documents,
             (SELECT count(*)::int FROM quiz_results WHERE user_id = ${uid}) AS tests,
             (SELECT count(*)::int FROM cards WHERE user_id = ${uid}) AS cards,
             (SELECT count(*)::int FROM ai_usage WHERE user_id = ${uid}) AS ai_requests`,
  ]);

  const lastPaid = payments.find((p) => p.status === "paid") || null;

  return json(200, {
    user: {
      name: user.name,
      email: user.email,
      image: user.image || null,
      created_at: user.createdAt,
    },
    login_methods: [...new Set(accounts.map((a) => (a.provider === "credential" ? "password" : a.provider)))],
    subscription: {
      plan: usage.plan,
      pro_until: plan?.pro_until || null, // may be in the past = expired
      last_payment: lastPaid ? { paid_at: lastPaid.paid_at, provider: lastPaid.provider, amount: Number(lastPaid.amount), days: lastPaid.days } : null,
    },
    usage,
    payments: payments.map((p) => ({ ...p, amount: Number(p.amount) })),
    counts,
  });
};

export const config = { path: "/api/profile" };

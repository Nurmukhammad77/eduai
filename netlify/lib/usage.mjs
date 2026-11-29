// AI-use accounting shared by every AI feature.
// Free plan: FREE_LIMIT AI requests in total (all features together).
// Pro: up to PRO_DAILY_LIMIT AI requests per day (Tashkent time) while
// user_plans.pro_until is in the future. The daily cap keeps the AI cost of a
// very active subscriber below the price of the subscription.
import { db } from "./auth.mjs";

export const FREE_LIMIT = 3;
export const PRO_DAILY_LIMIT = Number(process.env.PRO_DAILY_LIMIT || 30);

// Guards for the free plan, so new accounts cannot be farmed for free AI use:
// - one browser (device cookie) gets FREE_DEVICE_LIMIT free uses in total,
//   whichever accounts sign in on it;
// - email accounts that are not verified (not Google) share FREE_IP_DAILY
//   free uses per network per day;
// - all free users together get at most FREE_GLOBAL_DAILY uses per day, a hard
//   ceiling on what the free plan can cost.
export const FREE_DEVICE_LIMIT = Number(process.env.FREE_DEVICE_LIMIT || 3);
export const FREE_IP_DAILY = Number(process.env.FREE_IP_DAILY || 20);
export const FREE_GLOBAL_DAILY = Number(process.env.FREE_GLOBAL_DAILY || 300);

const DAY_START = "(date_trunc('day', NOW() AT TIME ZONE 'Asia/Tashkent') AT TIME ZONE 'Asia/Tashkent')";

export function summary(plan, used, proUntil = null, today = 0) {
  if (plan === "pro") {
    return {
      plan,
      used,
      limit: null,
      remaining: null,
      pro_until: proUntil,
      today,
      daily_limit: PRO_DAILY_LIMIT,
      daily_remaining: Math.max(0, PRO_DAILY_LIMIT - today),
    };
  }
  return { plan, used, limit: FREE_LIMIT, remaining: Math.max(0, FREE_LIMIT - used), pro_until: null };
}

const USAGE_SQL = `
  SELECT
    (SELECT count(*)::int FROM ai_usage WHERE user_id = $1) AS used,
    (SELECT count(*)::int FROM ai_usage
      WHERE user_id = $1
        AND created_at >= ${DAY_START}) AS today,
    COALESCE((SELECT CASE WHEN pro_until > NOW() THEN 'pro' ELSE 'free' END
              FROM user_plans WHERE user_id = $1), 'free') AS plan,
    (SELECT pro_until FROM user_plans WHERE user_id = $1) AS pro_until`;

export async function readUsage(userId) {
  const { rows } = await db.pool.query(USAGE_SQL, [userId]);
  const row = rows[0];
  return summary(row.plan, row.used, row.pro_until, row.today);
}

const FREE_GUARD_SQL = `
  SELECT
    (SELECT count(*)::int FROM ai_usage WHERE free AND $1::text IS NOT NULL AND device_id = $1) AS device_used,
    (SELECT count(*)::int FROM ai_usage
      WHERE free AND unverified AND $2::text IS NOT NULL AND ip = $2 AND created_at >= ${DAY_START}) AS ip_today,
    (SELECT count(*)::int FROM ai_usage WHERE free AND created_at >= ${DAY_START}) AS global_today,
    COALESCE((SELECT "emailVerified" FROM "user" WHERE id = $3), false) AS verified`;

// Reserves one use before calling the model. A per-user advisory lock makes
// parallel requests queue up, so neither limit can be exceeded; free uses also
// take one shared lock so the device, network and daily ceilings hold too.
// `client` is { device, ip } from lib/client.mjs.
// Returns { allowed: true, id, usage } or { allowed: false, reason, usage }.
export async function reserveUse(userId, feature, client = {}) {
  const device = client.device || null;
  const ip = client.ip || null;
  const conn = await db.pool.connect();
  try {
    await conn.query("BEGIN");
    await conn.query("SELECT pg_advisory_xact_lock(hashtext($1))", [userId]);
    const { rows } = await conn.query(USAGE_SQL, [userId]);
    const { used, plan, pro_until, today } = rows[0];
    const deny = async (reason) => {
      await conn.query("ROLLBACK");
      return { allowed: false, reason, usage: summary(plan, used, pro_until, today) };
    };
    if (plan !== "pro" && used >= FREE_LIMIT) return deny("limit_reached");
    if (plan === "pro" && today >= PRO_DAILY_LIMIT) return deny("daily_limit");

    const free = plan !== "pro";
    let unverified = false;
    if (free) {
      await conn.query("SELECT pg_advisory_xact_lock(hashtext('eduai-free-plan'))");
      const guard = (await conn.query(FREE_GUARD_SQL, [device, ip, userId])).rows[0];
      unverified = !guard.verified;
      if (guard.global_today >= FREE_GLOBAL_DAILY) return deny("free_busy");
      if (device && guard.device_used >= FREE_DEVICE_LIMIT) return deny("device_limit");
      if (unverified && ip && guard.ip_today >= FREE_IP_DAILY) return deny("network_limit");
    }
    const inserted = await conn.query(
      `INSERT INTO ai_usage (user_id, feature, free, unverified, device_id, ip)
       VALUES ($1, $2, $3, $4, $5, $6) RETURNING id`,
      [userId, feature, free, unverified, device, ip],
    );
    await conn.query("COMMIT");
    return { allowed: true, id: inserted.rows[0].id, usage: summary(plan, used + 1, pro_until, today + 1) };
  } catch (error) {
    await conn.query("ROLLBACK").catch(() => {});
    throw error;
  } finally {
    conn.release();
  }
}

// Gives a use back when the AI request failed, so failures never cost the student.
export async function refundUse(id) {
  // db.sql returns a thenable without .catch(), so a plain try/await is used.
  try {
    await db.sql`DELETE FROM ai_usage WHERE id = ${id}`;
  } catch (error) {
    console.error("refund failed:", error);
  }
}

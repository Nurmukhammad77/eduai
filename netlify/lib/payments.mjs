// Shared payment logic: price, which providers are switched on, and granting
// or revoking Pro when a payment completes or is refunded.
import { db } from "./auth.mjs";

export const PRICE_UZS = Number(process.env.PRO_PRICE_UZS || 49000);
export const PRO_DAYS = 30;
export const siteUrl = process.env.URL || "http://localhost:8888";

export const providers = {
  payme: Boolean(process.env.PAYME_MERCHANT_ID && process.env.PAYME_KEY),
  click: Boolean(process.env.CLICK_SERVICE_ID && process.env.CLICK_MERCHANT_ID && process.env.CLICK_SECRET_KEY),
  uzum: Boolean(process.env.UZUM_API_URL && process.env.UZUM_TERMINAL_ID && process.env.UZUM_API_KEY),
};

// Marks a payment paid and extends Pro by its number of days.
// Safe to call twice: the second call does nothing. `conn` is an optional pg client
// already inside a transaction; otherwise a new transaction is used.
export async function markPaid(paymentId, conn) {
  const run = async (c) => {
    const { rows } = await c.query(
      `UPDATE payments SET status = 'paid', paid_at = NOW()
       WHERE id = $1 AND status <> 'paid' RETURNING user_id, days`,
      [paymentId],
    );
    if (!rows.length) return false;
    const { user_id, days } = rows[0];
    await c.query(
      `INSERT INTO user_plans (user_id, plan, pro_until, updated_at)
       VALUES ($1, 'pro', NOW() + make_interval(days => $2), NOW())
       ON CONFLICT (user_id) DO UPDATE
         SET plan = 'pro',
             pro_until = GREATEST(COALESCE(user_plans.pro_until, NOW()), NOW()) + make_interval(days => $2),
             updated_at = NOW()`,
      [user_id, days],
    );
    return true;
  };
  return conn ? run(conn) : inTransaction(run);
}

// Takes back the days of a refunded payment.
export async function revokePaid(paymentId, conn) {
  const run = async (c) => {
    const { rows } = await c.query(
      `UPDATE payments SET status = 'cancelled' WHERE id = $1 AND status = 'paid' RETURNING user_id, days`,
      [paymentId],
    );
    if (!rows.length) return false;
    await c.query(
      `UPDATE user_plans SET pro_until = pro_until - make_interval(days => $2), updated_at = NOW()
       WHERE user_id = $1 AND pro_until IS NOT NULL`,
      [rows[0].user_id, rows[0].days],
    );
    return true;
  };
  return conn ? run(conn) : inTransaction(run);
}

export async function inTransaction(fn) {
  const conn = await db.pool.connect();
  try {
    await conn.query("BEGIN");
    const result = await fn(conn);
    await conn.query("COMMIT");
    return result;
  } catch (error) {
    await conn.query("ROLLBACK").catch(() => {});
    throw error;
  } finally {
    conn.release();
  }
}

// --- Uzum Checkout API (https://developer.uzumbank.uz/en/checkout/) ---

async function uzumCall(path, body) {
  const res = await fetch(process.env.UZUM_API_URL.replace(/\/$/, "") + path, {
    method: "POST",
    headers: {
      "Content-Type": "application/json",
      "Content-Language": "uz-UZ",
      "X-Terminal-Id": process.env.UZUM_TERMINAL_ID,
      "X-API-Key": process.env.UZUM_API_KEY,
    },
    body: JSON.stringify(body),
  });
  const data = await res.json().catch(() => ({}));
  if (!res.ok || data.errorCode !== 0) {
    throw new Error(`Uzum ${path} failed: HTTP ${res.status}, errorCode ${data.errorCode}, ${data.message || ""}`);
  }
  return data.result;
}

export async function uzumRegister(payment, userId) {
  return uzumCall("/api/v1/payment/register", {
    amount: payment.amount * 100, // tiyin
    clientId: userId,
    currency: 860,
    paymentDetails: `EDUAI Pro — ${payment.days} kun`,
    orderNumber: String(payment.id),
    successUrl: `${siteUrl}/app?paid=uzum`,
    failureUrl: `${siteUrl}/pro?failed=1`,
    viewType: "REDIRECT",
    paymentParams: { operationType: "PAYMENT", payType: "ONE_STEP" },
    sessionTimeoutSecs: 1800,
  });
}

// Asks Uzum for the real status of a payment and applies it. Callbacks are
// not signed, so this server-side check is what actually grants Pro.
export async function uzumSync(payment) {
  if (!providers.uzum || payment.provider !== "uzum" || !payment.provider_txn_id) return payment.status;
  const order = await uzumCall("/api/v1/payment/getOrderStatus", { orderId: payment.provider_txn_id });
  const paidEnough = Number(order.completedAmount) >= Number(payment.amount) * 100;
  if (order.merchantOrderId !== String(payment.id)) {
    console.error("[uzum] order number mismatch for payment", payment.id);
    return payment.status;
  }
  if (order.status === "COMPLETED" && paidEnough) {
    await markPaid(payment.id);
    return "paid";
  }
  if (order.status === "REFUNDED" || order.status === "REVERSED") {
    await revokePaid(payment.id);
    await db.sql`UPDATE payments SET status = 'cancelled' WHERE id = ${payment.id} AND status <> 'paid'`;
    return "cancelled";
  }
  if (order.status === "DECLINED") {
    await db.sql`UPDATE payments SET status = 'cancelled' WHERE id = ${payment.id} AND status IN ('created', 'pending')`;
    return "cancelled";
  }
  return payment.status;
}

// /api/checkout
//   GET  -> price, available providers, current plan, latest payment status
//   POST -> { provider: "payme" | "click" | "uzum" } -> { url } to send the student to
import { db } from "../lib/auth.mjs";
import { json, readJson, requireUser } from "../lib/ai.mjs";
import { PRICE_UZS, PRO_DAYS, providers, siteUrl, uzumRegister, uzumSync } from "../lib/payments.mjs";
import { readUsage } from "../lib/usage.mjs";

function paymeUrl(payment) {
  const base = process.env.PAYME_TEST === "1" ? "https://test.paycom.uz" : "https://checkout.paycom.uz";
  const params = [
    `m=${process.env.PAYME_MERCHANT_ID}`,
    `ac.order_id=${payment.id}`,
    `a=${payment.amount * 100}`,
    `c=${siteUrl}/app?paid=payme`,
    "l=uz",
  ].join(";");
  return `${base}/${Buffer.from(params).toString("base64")}`;
}

function clickUrl(payment) {
  const q = new URLSearchParams({
    service_id: process.env.CLICK_SERVICE_ID,
    merchant_id: process.env.CLICK_MERCHANT_ID,
    amount: String(payment.amount),
    transaction_param: String(payment.id),
    return_url: `${siteUrl}/app?paid=click`,
  });
  return `https://my.click.uz/services/pay?${q}`;
}

export default async (req) => {
  const { user, error } = await requireUser(req);
  if (error) return error;

  if (req.method === "GET") {
    let [latest] = await db.sql`
      SELECT * FROM payments WHERE user_id = ${user.id} ORDER BY created_at DESC LIMIT 1`;
    if (latest && latest.provider === "uzum" && ["created", "pending"].includes(latest.status)) {
      try {
        latest.status = await uzumSync(latest);
      } catch (e) {
        console.error("[checkout] uzum status check failed:", e.message);
      }
    }
    return json(200, {
      price: PRICE_UZS,
      days: PRO_DAYS,
      providers,
      usage: await readUsage(user.id),
      latest: latest ? { id: latest.id, provider: latest.provider, status: latest.status } : null,
    });
  }

  if (req.method !== "POST") return json(405, { error: "method_not_allowed" });

  const body = await readJson(req);
  const provider = body?.provider;
  if (!["payme", "click", "uzum"].includes(provider)) return json(400, { error: "invalid_provider" });
  if (!providers[provider]) return json(503, { error: "provider_not_configured" });

  const [payment] = await db.sql`
    INSERT INTO payments (user_id, provider, amount, days)
    VALUES (${user.id}, ${provider}, ${PRICE_UZS}, ${PRO_DAYS})
    RETURNING id, provider, amount, days`;

  try {
    if (provider === "payme") return json(200, { url: paymeUrl(payment) });
    if (provider === "click") return json(200, { url: clickUrl(payment) });

    const order = await uzumRegister(payment, user.id);
    await db.sql`UPDATE payments SET provider_txn_id = ${order.orderId}, status = 'pending' WHERE id = ${payment.id}`;
    return json(200, { url: order.paymentRedirectUrl });
  } catch (e) {
    console.error(`[checkout] ${provider} start failed:`, e.message);
    await db.sql`UPDATE payments SET status = 'cancelled' WHERE id = ${payment.id}`;
    return json(502, { error: "payment_start_failed" });
  }
};

export const config = { path: "/api/checkout" };

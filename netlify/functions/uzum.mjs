// /api/uzum/callback — Uzum Checkout callback. The callback is not signed, so it
// only tells us *which* payment to re-check; Pro is granted after asking Uzum
// directly for the order status (uzumSync).
import { db } from "../lib/auth.mjs";
import { uzumSync } from "../lib/payments.mjs";

export default async (req) => {
  if (req.method !== "POST") return new Response("Method not allowed", { status: 405 });

  let body = {};
  try {
    body = await req.json();
  } catch {
    return Response.json({ ok: false }, { status: 400 });
  }

  const paymentId = Number(body.orderNumber);
  const uzumOrderId = typeof body.orderId === "string" ? body.orderId : "";
  if (Number.isInteger(paymentId) && uzumOrderId) {
    const [payment] = await db.sql`
      SELECT * FROM payments WHERE id = ${paymentId} AND provider = 'uzum' AND provider_txn_id = ${uzumOrderId}`;
    if (payment) {
      try {
        await uzumSync(payment);
      } catch (e) {
        console.error("[uzum] status sync failed:", e.message);
        return Response.json({ ok: false }, { status: 500 }); // Uzum retries up to 5 times
      }
    }
  }
  return Response.json({ ok: true });
};

export const config = { path: "/api/uzum/callback" };

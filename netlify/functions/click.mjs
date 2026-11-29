// /api/click/prepare and /api/click/complete — Click SHOP API.
// Click's servers call these with form-encoded data signed with CLICK_SECRET_KEY (MD5).
import { createHash, timingSafeEqual } from "node:crypto";
import { inTransaction, markPaid } from "../lib/payments.mjs";

const ERR = {
  OK: [0, "Success"],
  SIGN: [-1, "SIGN CHECK FAILED!"],
  AMOUNT: [-2, "Incorrect parameter amount"],
  ACTION: [-3, "Action not found"],
  PAID: [-4, "Already paid"],
  ORDER: [-5, "User does not exist"],
  TXN: [-6, "Transaction does not exist"],
  REQUEST: [-8, "Error in request from click"],
  CANCELLED: [-9, "Transaction cancelled"],
};

const md5 = (s) => createHash("md5").update(s).digest("hex");

function signOk(f, withPrepareId) {
  const parts = [
    f.click_trans_id,
    f.service_id,
    process.env.CLICK_SECRET_KEY,
    f.merchant_trans_id,
    withPrepareId ? f.merchant_prepare_id : "",
    f.amount,
    f.action,
    f.sign_time,
  ];
  const expected = Buffer.from(md5(parts.join("")));
  const got = Buffer.from(String(f.sign_string || "").toLowerCase());
  return got.length === expected.length && timingSafeEqual(got, expected);
}

export default async (req) => {
  const isComplete = new URL(req.url).pathname.endsWith("/complete");
  let f = {};
  try {
    f = Object.fromEntries(new URLSearchParams(await req.text()));
  } catch {
    // falls through to REQUEST error
  }

  const answer = ([error, error_note], extra = {}) =>
    Response.json({
      click_trans_id: f.click_trans_id ? Number(f.click_trans_id) : null,
      merchant_trans_id: f.merchant_trans_id ?? null,
      ...extra,
      error,
      error_note,
    });

  const required = ["click_trans_id", "service_id", "merchant_trans_id", "amount", "action", "sign_time", "sign_string"];
  if (isComplete) required.push("merchant_prepare_id");
  if (required.some((k) => f[k] === undefined)) return answer(ERR.REQUEST);
  if (!process.env.CLICK_SECRET_KEY || f.service_id !== process.env.CLICK_SERVICE_ID) return answer(ERR.REQUEST);
  if (!signOk(f, isComplete)) return answer(ERR.SIGN);
  if (f.action !== (isComplete ? "1" : "0")) return answer(ERR.ACTION);

  const orderId = Number(f.merchant_trans_id);
  if (!Number.isInteger(orderId)) return answer(ERR.ORDER);

  try {
    return await inTransaction(async (c) => {
      const { rows } = await c.query("SELECT * FROM payments WHERE id = $1 FOR UPDATE", [orderId]);
      const p = rows[0];
      if (!p || p.provider !== "click") return answer(ERR.ORDER);
      if (Math.abs(Number(f.amount) - Number(p.amount)) > 0.009) return answer(ERR.AMOUNT);
      if (p.status === "paid") return answer(ERR.PAID);
      if (p.status === "cancelled") return answer(ERR.CANCELLED);

      if (!isComplete) {
        await c.query(
          "UPDATE payments SET status = 'pending', provider_txn_id = $2 WHERE id = $1",
          [p.id, String(f.click_trans_id)],
        );
        return answer(ERR.OK, { merchant_prepare_id: Number(p.id) }); // Click expects an integer
      }

      if (Number(f.merchant_prepare_id) !== Number(p.id) || p.provider_txn_id !== String(f.click_trans_id)) {
        return answer(ERR.TXN);
      }
      if (Number(f.error) < 0) {
        await c.query("UPDATE payments SET status = 'cancelled' WHERE id = $1", [p.id]);
        return answer(ERR.CANCELLED);
      }
      await markPaid(p.id, c);
      return answer(ERR.OK, { merchant_confirm_id: Number(p.id) });
    });
  } catch (e) {
    console.error("[click]", e);
    return answer([-7, "Failed to update payment"]);
  }
};

export const config = { path: ["/api/click/prepare", "/api/click/complete"] };

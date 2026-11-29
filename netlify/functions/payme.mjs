// /api/payme — Payme Merchant API (JSON-RPC). Payme's servers call this; students never do.
// Auth: HTTP Basic "Paycom:<PAYME_KEY>". Amounts are in tiyin. Times are in ms.
import { timingSafeEqual } from "node:crypto";
import { db } from "../lib/auth.mjs";
import { inTransaction, markPaid, revokePaid } from "../lib/payments.mjs";

const TIMEOUT_MS = 12 * 60 * 60 * 1000; // Payme: a created transaction expires after 12 hours

const MSG = {
  auth: { ru: "Недостаточно привилегий", uz: "Ruxsat yo‘q", en: "Insufficient privileges" },
  amount: { ru: "Неверная сумма", uz: "Noto‘g‘ri summa", en: "Invalid amount" },
  order: { ru: "Заказ не найден", uz: "Buyurtma topilmadi", en: "Order not found" },
  busy: { ru: "Заказ уже оплачивается или оплачен", uz: "Buyurtma to‘lanmoqda yoki to‘langan", en: "Order is already being paid or paid" },
  txn: { ru: "Транзакция не найдена", uz: "Tranzaksiya topilmadi", en: "Transaction not found" },
  perform: { ru: "Невозможно выполнить операцию", uz: "Amalni bajarib bo‘lmaydi", en: "Unable to perform operation" },
  method: { ru: "Метод не найден", uz: "Metod topilmadi", en: "Method not found" },
  parse: { ru: "Ошибка разбора JSON", uz: "JSON xatosi", en: "JSON parse error" },
};

class RpcError extends Error {
  constructor(code, message, data) {
    super(message.en);
    this.code = code;
    this.rpcMessage = message;
    this.data = data;
  }
}

const reply = (id, payload) => Response.json({ jsonrpc: "2.0", id, ...payload });

function authorized(req) {
  const key = process.env.PAYME_KEY;
  const header = req.headers.get("authorization") || "";
  if (!key || !header.startsWith("Basic ")) return false;
  const expected = Buffer.from(`Basic ${Buffer.from(`Paycom:${key}`).toString("base64")}`);
  const got = Buffer.from(header);
  return got.length === expected.length && timingSafeEqual(got, expected);
}

function txnView(p) {
  return {
    create_time: Number(p.provider_create_time) || 0,
    perform_time: Number(p.perform_time) || 0,
    cancel_time: Number(p.cancel_time) || 0,
    transaction: String(p.id),
    state: p.provider_state,
    reason: p.cancel_reason ?? null,
  };
}

// Validates the order referenced by account.order_id against amount.
async function checkOrder(c, params) {
  const orderId = Number(params?.account?.order_id);
  if (!Number.isInteger(orderId)) throw new RpcError(-31050, MSG.order, "order_id");
  const { rows } = await c.query("SELECT * FROM payments WHERE id = $1 FOR UPDATE", [orderId]);
  const p = rows[0];
  if (!p || p.provider !== "payme") throw new RpcError(-31050, MSG.order, "order_id");
  if (Number(params.amount) !== Number(p.amount) * 100) throw new RpcError(-31001, MSG.amount);
  return p;
}

async function findTxn(c, id) {
  const { rows } = await c.query(
    "SELECT * FROM payments WHERE provider = 'payme' AND provider_txn_id = $1 FOR UPDATE",
    [String(id)],
  );
  if (!rows[0]) throw new RpcError(-31003, MSG.txn);
  return rows[0];
}

async function cancelExpired(c, p) {
  await c.query(
    "UPDATE payments SET provider_state = -1, cancel_time = $2, cancel_reason = 4, status = 'cancelled' WHERE id = $1",
    [p.id, Date.now()],
  );
}

const methods = {
  async CheckPerformTransaction(params) {
    return inTransaction(async (c) => {
      const p = await checkOrder(c, params);
      if (p.status !== "created") throw new RpcError(-31051, MSG.busy, "order_id");
      return { allow: true };
    });
  },

  async CreateTransaction(params) {
    return inTransaction(async (c) => {
      const existing = await c.query(
        "SELECT * FROM payments WHERE provider = 'payme' AND provider_txn_id = $1 FOR UPDATE",
        [String(params.id)],
      );
      if (existing.rows[0]) {
        const p = existing.rows[0];
        if (p.provider_state !== 1) throw new RpcError(-31008, MSG.perform);
        if (Date.now() - Number(p.provider_create_time) > TIMEOUT_MS) {
          await cancelExpired(c, p);
          throw new RpcError(-31008, MSG.perform);
        }
        return { create_time: Number(p.provider_create_time), transaction: String(p.id), state: 1 };
      }
      const p = await checkOrder(c, params);
      if (p.status !== "created") throw new RpcError(-31051, MSG.busy, "order_id");
      const now = Date.now();
      await c.query(
        `UPDATE payments SET status = 'pending', provider_txn_id = $2, provider_state = 1,
                provider_time = $3, provider_create_time = $4 WHERE id = $1`,
        [p.id, String(params.id), Number(params.time) || now, now],
      );
      return { create_time: now, transaction: String(p.id), state: 1 };
    });
  },

  async PerformTransaction(params) {
    return inTransaction(async (c) => {
      const p = await findTxn(c, params.id);
      if (p.provider_state === 2) return { transaction: String(p.id), perform_time: Number(p.perform_time), state: 2 };
      if (p.provider_state !== 1) throw new RpcError(-31008, MSG.perform);
      if (Date.now() - Number(p.provider_create_time) > TIMEOUT_MS) {
        await cancelExpired(c, p);
        throw new RpcError(-31008, MSG.perform);
      }
      const now = Date.now();
      await c.query("UPDATE payments SET provider_state = 2, perform_time = $2 WHERE id = $1", [p.id, now]);
      await markPaid(p.id, c);
      return { transaction: String(p.id), perform_time: now, state: 2 };
    });
  },

  async CancelTransaction(params) {
    return inTransaction(async (c) => {
      const p = await findTxn(c, params.id);
      if (p.provider_state === -1 || p.provider_state === -2) {
        return { transaction: String(p.id), cancel_time: Number(p.cancel_time), state: p.provider_state };
      }
      const now = Date.now();
      const state = p.provider_state === 2 ? -2 : -1;
      if (state === -2) await revokePaid(p.id, c);
      await c.query(
        "UPDATE payments SET provider_state = $2, cancel_time = $3, cancel_reason = $4, status = 'cancelled' WHERE id = $1",
        [p.id, state, now, Number.isInteger(params.reason) ? params.reason : null],
      );
      return { transaction: String(p.id), cancel_time: now, state };
    });
  },

  async CheckTransaction(params) {
    return inTransaction(async (c) => txnView(await findTxn(c, params.id)));
  },

  async GetStatement(params) {
    const { rows } = await db.pool.query(
      `SELECT * FROM payments WHERE provider = 'payme' AND provider_txn_id IS NOT NULL
         AND provider_time BETWEEN $1 AND $2 ORDER BY provider_time`,
      [Number(params.from) || 0, Number(params.to) || 0],
    );
    return {
      transactions: rows.map((p) => ({
        id: p.provider_txn_id,
        time: Number(p.provider_time),
        amount: Number(p.amount) * 100,
        account: { order_id: String(p.id) },
        ...txnView(p),
      })),
    };
  },
};

export default async (req) => {
  let body = null;
  try {
    body = await req.json();
  } catch {
    return reply(null, { error: { code: -32700, message: MSG.parse } });
  }
  const id = body?.id ?? null;

  if (!authorized(req)) return reply(id, { error: { code: -32504, message: MSG.auth } });

  const method = methods[body?.method];
  if (!method) return reply(id, { error: { code: -32601, message: MSG.method, data: body?.method } });

  try {
    return reply(id, { result: await method(body.params || {}) });
  } catch (e) {
    if (e instanceof RpcError) return reply(id, { error: { code: e.code, message: e.rpcMessage, data: e.data } });
    console.error("[payme]", body?.method, e);
    return reply(id, { error: { code: -32400, message: { ru: "Системная ошибка", uz: "Tizim xatosi", en: "System error" } } });
  }
};

export const config = { path: "/api/payme" };

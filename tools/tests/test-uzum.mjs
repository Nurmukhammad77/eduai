// Local test of the Uzum flow with Uzum's API simulated (fetch is mocked).
import { NetlifyDB } from "@netlify/database-dev";

const localDb = new NetlifyDB();
const url = await localDb.start();
await localDb.applyMigrations("./netlify/database/migrations");
Object.assign(process.env, {
  NETLIFY_DB_URL: url,
  URL: "https://eduai-uz.netlify.app",
  UZUM_API_URL: "https://uzum.test",
  UZUM_TERMINAL_ID: "11111111-1111-1111-1111-111111111111",
  UZUM_API_KEY: "22222222-2222-2222-2222-222222222222",
});

// Simulated Uzum Checkout server
let uzumStatus = "REGISTERED";
const seen = [];
const realFetch = globalThis.fetch;
globalThis.fetch = async (input, init) => {
  const u = String(input);
  if (!u.startsWith("https://uzum.test")) return realFetch(input, init);
  const body = JSON.parse(init.body);
  seen.push({ path: new URL(u).pathname, headers: init.headers, body });
  if (u.endsWith("/api/v1/payment/register")) {
    return Response.json({ errorCode: 0, result: { orderId: "aaaaaaaa-0000-0000-0000-000000000001", paymentRedirectUrl: "https://pay.uzum.test/form/1" } });
  }
  if (u.endsWith("/api/v1/payment/getOrderStatus")) {
    return Response.json({ errorCode: 0, result: { orderId: body.orderId, status: uzumStatus, merchantOrderId: "1", amount: 4900000, totalAmount: 4900000, completedAmount: uzumStatus === "COMPLETED" ? 4900000 : 0, refundedAmount: 0, reversedAmount: 0, operations: [] } });
  }
  return Response.json({ errorCode: 2000 }, { status: 400 });
};

const { db } = await import("./netlify/lib/auth.mjs");
const { uzumRegister } = await import("./netlify/lib/payments.mjs");
const callback = (await import("./netlify/functions/uzum.mjs")).default;
const { readUsage } = await import("./netlify/lib/usage.mjs");

let failures = 0;
const check = (name, cond, extra = "") => {
  console.log(`${cond ? "PASS" : "FAIL"}  ${name}${extra ? "  — " + extra : ""}`);
  if (!cond) failures += 1;
};

await db.sql`INSERT INTO "user" (id, name, email, "emailVerified", "createdAt", "updatedAt") VALUES ('u1', 'T', 't@x.com', true, NOW(), NOW())`;
const [p] = await db.sql`INSERT INTO payments (user_id, provider, amount, days) VALUES ('u1', 'uzum', 49000, 30) RETURNING id, amount, days`;

const order = await uzumRegister(p, "u1");
const reg = seen[0];
check("Register: correct path and auth headers", reg.path === "/api/v1/payment/register" && reg.headers["X-Terminal-Id"] && reg.headers["X-API-Key"]);
check("Register: amount in tiyin, UZS, ONE_STEP, order number", reg.body.amount === 4900000 && reg.body.currency === 860 && reg.body.paymentParams.payType === "ONE_STEP" && reg.body.orderNumber === String(p.id));
check("Register: returns redirect URL", order.paymentRedirectUrl === "https://pay.uzum.test/form/1");
await db.sql`UPDATE payments SET provider_txn_id = ${order.orderId}, status = 'pending' WHERE id = ${p.id}`;

const send = (b) => callback(new Request("https://x/api/uzum/callback", { method: "POST", headers: { "Content-Type": "application/json" }, body: JSON.stringify(b) }));

// Forged callback: says SUCCESS but Uzum reports DECLINED -> no Pro
uzumStatus = "DECLINED";
let res = await send({ orderId: order.orderId, orderNumber: String(p.id), operationState: "SUCCESS", operationType: "AUTHORIZE" });
let u = await readUsage("u1");
check("Forged SUCCESS callback does not grant Pro (Uzum says DECLINED)", res.status === 200 && u.plan === "free");

// Real success
await db.sql`UPDATE payments SET status = 'pending' WHERE id = ${p.id}`;
uzumStatus = "COMPLETED";
res = await send({ orderId: order.orderId, orderNumber: String(p.id), operationState: "SUCCESS", operationType: "AUTHORIZE" });
u = await readUsage("u1");
check("COMPLETED -> Pro granted for 30 days", u.plan === "pro", `pro_until=${u.pro_until}`);

res = await send({ orderId: order.orderId, orderNumber: String(p.id), operationState: "SUCCESS", operationType: "AUTHORIZE" });
const days = (Date.parse((await readUsage("u1")).pro_until) - Date.now()) / 86400000;
check("Repeated callback does not add days twice", days < 30.1, `days=${days.toFixed(2)}`);

// Callback with mismatched orderId is ignored
res = await send({ orderId: "bbbbbbbb-0000-0000-0000-000000000009", orderNumber: String(p.id), operationState: "SUCCESS" });
check("Callback with unknown Uzum orderId ignored", res.status === 200);

// Refund
uzumStatus = "REFUNDED";
await send({ orderId: order.orderId, orderNumber: String(p.id), operationState: "SUCCESS", operationType: "REFUND" });
u = await readUsage("u1");
check("REFUNDED -> Pro taken back", u.plan === "free");

console.log(failures ? `\n${failures} FAILED` : "\nALL PASSED");
await db.pool.end().catch(() => {});
await localDb.stop();
process.exit(failures ? 1 : 0);

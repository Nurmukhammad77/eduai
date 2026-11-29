// Local end-to-end test of the Payme and Click endpoints against an in-memory Postgres.
import { createHash } from "node:crypto";
import { NetlifyDB } from "@netlify/database-dev";

const localDb = new NetlifyDB();
const url = await localDb.start();
await localDb.applyMigrations("./netlify/database/migrations");

Object.assign(process.env, {
  NETLIFY_DB_URL: url,
  URL: "https://eduai-uz.netlify.app",
  PAYME_MERCHANT_ID: "test-merchant",
  PAYME_KEY: "test-key",
  CLICK_SERVICE_ID: "111",
  CLICK_MERCHANT_ID: "222",
  CLICK_SECRET_KEY: "click-secret",
});

const { db } = await import("./netlify/lib/auth.mjs");
const payme = (await import("./netlify/functions/payme.mjs")).default;
const click = (await import("./netlify/functions/click.mjs")).default;
const { readUsage } = await import("./netlify/lib/usage.mjs");

let failures = 0;
const check = (name, cond, extra = "") => {
  console.log(`${cond ? "PASS" : "FAIL"}  ${name}${extra ? "  — " + extra : ""}`);
  if (!cond) failures += 1;
};

await db.sql`INSERT INTO "user" (id, name, email, "emailVerified", "createdAt", "updatedAt")
             VALUES ('u1', 'Test', 't@example.com', true, NOW(), NOW())`;
const newPayment = async (provider) =>
  (await db.sql`INSERT INTO payments (user_id, provider, amount, days) VALUES ('u1', ${provider}, 49000, 30) RETURNING id`)[0].id;

const auth = "Basic " + Buffer.from("Paycom:test-key").toString("base64");
const rpc = async (method, params, authHeader = auth) => {
  const res = await payme(new Request("https://x/api/payme", {
    method: "POST",
    headers: { "Content-Type": "application/json", Authorization: authHeader },
    body: JSON.stringify({ id: 1, method, params }),
  }));
  return res.json();
};

// ---------------- Payme ----------------
const p1 = await newPayment("payme");
const amount = 49000 * 100;

let r = await rpc("CheckPerformTransaction", { amount, account: { order_id: String(p1) } }, "Basic " + Buffer.from("Paycom:wrong").toString("base64"));
check("Payme: wrong key rejected (-32504)", r.error?.code === -32504);

r = await rpc("CheckPerformTransaction", { amount: amount + 100, account: { order_id: String(p1) } });
check("Payme: wrong amount rejected (-31001)", r.error?.code === -31001);

r = await rpc("CheckPerformTransaction", { amount, account: { order_id: "999999" } });
check("Payme: unknown order rejected (-31050)", r.error?.code === -31050);

r = await rpc("CheckPerformTransaction", { amount, account: { order_id: String(p1) } });
check("Payme: CheckPerformTransaction allows", r.result?.allow === true);

r = await rpc("CreateTransaction", { id: "pm-txn-1", time: Date.now(), amount, account: { order_id: String(p1) } });
check("Payme: CreateTransaction state 1", r.result?.state === 1 && r.result?.transaction === String(p1));
const createTime = r.result?.create_time;

r = await rpc("CreateTransaction", { id: "pm-txn-1", time: Date.now(), amount, account: { order_id: String(p1) } });
check("Payme: repeated CreateTransaction is idempotent", r.result?.create_time === createTime);

r = await rpc("CreateTransaction", { id: "pm-txn-OTHER", time: Date.now(), amount, account: { order_id: String(p1) } });
check("Payme: second transaction for busy order rejected (-31051)", r.error?.code === -31051);

let u = await readUsage("u1");
check("Before payment: plan is free", u.plan === "free");

r = await rpc("PerformTransaction", { id: "pm-txn-1" });
check("Payme: PerformTransaction state 2", r.result?.state === 2);
const performTime = r.result?.perform_time;

u = await readUsage("u1");
const days = (Date.parse(u.pro_until) - Date.now()) / 86400000;
check("After Payme payment: plan is pro for ~30 days", u.plan === "pro" && days > 29.9 && days < 30.1, `days=${days.toFixed(2)}`);

r = await rpc("PerformTransaction", { id: "pm-txn-1" });
check("Payme: repeated PerformTransaction is idempotent", r.result?.perform_time === performTime);
u = await readUsage("u1");
const days2 = (Date.parse(u.pro_until) - Date.now()) / 86400000;
check("Repeated perform did not add days twice", days2 < 30.1, `days=${days2.toFixed(2)}`);

r = await rpc("CheckTransaction", { id: "pm-txn-1" });
check("Payme: CheckTransaction", r.result?.state === 2 && r.result?.perform_time === performTime && r.result?.reason === null);

r = await rpc("GetStatement", { from: 0, to: Date.now() + 1000 });
check("Payme: GetStatement lists the transaction", r.result?.transactions?.length === 1 && r.result.transactions[0].id === "pm-txn-1" && r.result.transactions[0].amount === amount);

r = await rpc("PerformTransaction", { id: "missing" });
check("Payme: unknown transaction (-31003)", r.error?.code === -31003);

r = await rpc("CancelTransaction", { id: "pm-txn-1", reason: 5 });
check("Payme: cancel after perform = refund (state -2)", r.result?.state === -2);
u = await readUsage("u1");
check("After refund: Pro taken back", u.plan === "free", `plan=${u.plan}`);

r = await rpc("CancelTransaction", { id: "pm-txn-1", reason: 5 });
check("Payme: repeated cancel is idempotent", r.result?.state === -2);

// cancel before perform
const p2 = await newPayment("payme");
await rpc("CreateTransaction", { id: "pm-txn-2", time: Date.now(), amount, account: { order_id: String(p2) } });
r = await rpc("CancelTransaction", { id: "pm-txn-2", reason: 3 });
check("Payme: cancel before perform (state -1)", r.result?.state === -1);
r = await rpc("PerformTransaction", { id: "pm-txn-2" });
check("Payme: cannot perform a cancelled transaction (-31008)", r.error?.code === -31008);

r = await rpc("NoSuchMethod", {});
check("Payme: unknown method (-32601)", r.error?.code === -32601);

// ---------------- Click ----------------
const c1 = await newPayment("click");
const md5 = (s) => createHash("md5").update(s).digest("hex");
const clickCall = async (path, f) => {
  const res = await click(new Request(`https://x/api/click/${path}`, {
    method: "POST",
    headers: { "Content-Type": "application/x-www-form-urlencoded" },
    body: new URLSearchParams(f).toString(),
  }));
  return res.json();
};
const base = { click_trans_id: "777", service_id: "111", click_paydoc_id: "1", merchant_trans_id: String(c1), amount: "49000.00", error: "0", error_note: "Success", sign_time: "2026-11-27 10:00:00" };
const prepSign = (f) => md5(f.click_trans_id + f.service_id + "click-secret" + f.merchant_trans_id + f.amount + f.action + f.sign_time);
const compSign = (f) => md5(f.click_trans_id + f.service_id + "click-secret" + f.merchant_trans_id + f.merchant_prepare_id + f.amount + f.action + f.sign_time);

let prep = { ...base, action: "0" };
r = await clickCall("prepare", { ...prep, sign_string: "bad" });
check("Click: bad signature rejected (-1)", r.error === -1);

r = await clickCall("prepare", { ...prep, amount: "1000.00", sign_string: prepSign({ ...prep, amount: "1000.00" }) });
check("Click: wrong amount rejected (-2)", r.error === -2);

r = await clickCall("prepare", { ...prep, sign_string: prepSign(prep) });
check("Click: prepare OK", r.error === 0 && r.merchant_prepare_id === Number(c1));

const comp = { ...base, action: "1", merchant_prepare_id: String(c1) };
r = await clickCall("complete", { ...comp, sign_string: compSign(comp) });
check("Click: complete OK", r.error === 0 && r.merchant_confirm_id === Number(c1));

u = await readUsage("u1");
const cdays = (Date.parse(u.pro_until) - Date.now()) / 86400000;
check("After Click payment: plan is pro for ~30 days", u.plan === "pro" && cdays > 29.9 && cdays < 30.1, `days=${cdays.toFixed(2)}`);

r = await clickCall("complete", { ...comp, sign_string: compSign(comp) });
check("Click: repeated complete says already paid (-4)", r.error === -4);

// Click reports a failed payment on complete
const c2 = await newPayment("click");
const prep2 = { ...base, click_trans_id: "888", merchant_trans_id: String(c2), action: "0" };
await clickCall("prepare", { ...prep2, sign_string: prepSign(prep2) });
const comp2 = { ...prep2, action: "1", merchant_prepare_id: String(c2), error: "-5017" };
r = await clickCall("complete", { ...comp2, sign_string: compSign(comp2) });
check("Click: failed payment cancels order (-9)", r.error === -9);

// A second paid payment extends Pro instead of resetting it
const p3 = await newPayment("payme");
await rpc("CreateTransaction", { id: "pm-txn-3", time: Date.now(), amount, account: { order_id: String(p3) } });
await rpc("PerformTransaction", { id: "pm-txn-3" });
u = await readUsage("u1");
const both = (Date.parse(u.pro_until) - Date.now()) / 86400000;
check("Two payments stack to ~60 days", both > 59.9 && both < 60.1, `days=${both.toFixed(2)}`);

console.log(failures ? `\n${failures} FAILED` : "\nALL PASSED");
await db.pool.end().catch(() => {});
await localDb.stop();
process.exit(failures ? 1 : 0);

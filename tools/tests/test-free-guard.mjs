// Local test: free-plan abuse guards (device, network, daily ceiling) and the
// sign-up rate limit. Claude is simulated (fetch is mocked).
import { NetlifyDB } from "@netlify/database-dev";

const localDb = new NetlifyDB();
const url = await localDb.start();
await localDb.applyMigrations("./netlify/database/migrations");
Object.assign(process.env, {
  NETLIFY_DB_URL: url,
  URL: "http://localhost:8888",
  ANTHROPIC_BASE_URL: "https://anthropic.test",
  ANTHROPIC_API_KEY: "test",
  FREE_DEVICE_LIMIT: "3",
  FREE_IP_DAILY: "5",
  FREE_GLOBAL_DAILY: "12",
});

const realFetch = globalThis.fetch;
globalThis.fetch = async (input, init) => {
  const u = typeof input === "string" ? input : input.url;
  if (!u.startsWith("https://anthropic.test")) return realFetch(input, init);
  const body = JSON.parse(init.body);
  const last = body.messages.at(-1).content;
  if (String(typeof last === "string" ? last : JSON.stringify(last)).includes("FAIL")) {
    return Response.json({ type: "error", error: { type: "api_error", message: "boom" } }, { status: 500 });
  }
  return Response.json({ id: "m", type: "message", role: "assistant", model: body.model, content: [{ type: "text", text: "Javob." }], stop_reason: "end_turn", stop_sequence: null, usage: { input_tokens: 1, output_tokens: 1 } });
};

const { db } = await import("./netlify/lib/auth.mjs");
const authFn = (await import("./netlify/functions/auth.mjs")).default;
const teacher = (await import("./netlify/functions/teacher.mjs")).default;
const { clientIp } = await import("./netlify/lib/client.mjs");

let failures = 0;
const check = (name, cond, extra = "") => {
  console.log(`${cond ? "PASS" : "FAIL"}  ${name}${extra ? "  — " + extra : ""}`);
  if (!cond) failures += 1;
};
const H = { "Content-Type": "application/json", Origin: "http://localhost:8888" };
let n = 0;

async function signUp(ip) {
  n += 1;
  const res = await authFn(new Request("http://localhost:8888/api/auth/sign-up/email", {
    method: "POST",
    headers: { ...H, "x-nf-client-connection-ip": ip },
    body: JSON.stringify({ name: "User " + n, email: `user${n}@example.com`, password: "password123" }),
  }));
  const set = res.headers.getSetCookie();
  const cookies = Object.fromEntries(set.map((c) => c.split(";")[0].split(/=(.*)/s).slice(0, 2)));
  const body = await res.json().catch(() => ({}));
  return { status: res.status, set, cookies, id: body.user?.id };
}
const sessionOf = (u) => Object.entries(u.cookies).filter(([k]) => k !== "eduai_did").map(([k, v]) => `${k}=${v}`).join("; ");
const ask = async (u, ip, { device = u.cookies.eduai_did, text = "Savol" } = {}) => {
  const res = await teacher(new Request("http://localhost:8888/api/teacher", {
    method: "POST",
    headers: { ...H, "x-nf-client-connection-ip": ip, Cookie: sessionOf(u) + (device ? `; eduai_did=${device}` : "") },
    body: JSON.stringify({ messages: [{ role: "user", content: text }] }),
  }));
  return { status: res.status, data: await res.json() };
};

// ---------- device cookie ----------
const a = await signUp("10.0.0.1");
check("Sign-up response keeps the session cookie and adds a device cookie",
  a.status === 200 && Object.keys(a.cookies).some((k) => k.includes("session_token")) && /^[0-9a-f-]{36}$/.test(a.cookies.eduai_did || ""),
  Object.keys(a.cookies).join(", "));
check("Device cookie is HttpOnly, Secure and long-lived", a.set.some((c) => c.startsWith("eduai_did=") && /HttpOnly/.test(c) && /Secure/.test(c) && /Max-Age=63072000/.test(c)));

// ---------- per device ----------
let r;
for (let i = 1; i <= 3; i++) r = await ask(a, "10.0.0.1");
check("User A: 3 free uses on their browser", r.status === 200 && r.data.usage.remaining === 0);

const b = await signUp("10.0.0.2");
r = await ask(b, "10.0.0.2", { device: a.cookies.eduai_did });
check("New account in the SAME browser gets no new free uses (device_limit 402)", r.status === 402 && r.data.error === "device_limit");
r = await ask(b, "10.0.0.2");
check("Same new account on its own browser works", r.status === 200);

// ---------- failures are refunded and do not use up the device ----------
const h = await signUp("10.0.0.7");
r = await ask(h, "10.0.0.11", { text: "FAIL" });
const [{ c: hRows }] = await db.sql`SELECT count(*)::int AS c FROM ai_usage WHERE user_id = ${h.id}`;
check("Failed AI request is refunded (no use recorded)", r.status === 502 && hRows === 0);

// ---------- per network (unverified email accounts) ----------
const c = await signUp("10.0.0.3");
const d = await signUp("10.0.0.4");
for (let i = 0; i < 3; i++) await ask(c, "10.0.0.9");
r = await ask(d, "10.0.0.9");
check("Network: 4th free use from one network still allowed", r.status === 200);
r = await ask(d, "10.0.0.9");
check("Network: 5th free use allowed", r.status === 200);
r = await ask(d, "10.0.0.9");
check("Network: 6th unverified free use blocked (network_limit 429)", r.status === 429 && r.data.error === "network_limit");

const v = await signUp("10.0.0.6");
await db.sql`UPDATE "user" SET "emailVerified" = true WHERE id = ${v.id}`;
r = await ask(v, "10.0.0.9");
check("Verified (Google) account on the same busy network is still allowed", r.status === 200);

// IPv6: the whole /64 block counts as one network
const ip6 = (ip) => clientIp(new Request("http://x", { headers: { "x-nf-client-connection-ip": ip } }));
check("IPv6 addresses in one /64 count as the same network",
  ip6("2a02:4780:0:1::a") === ip6("2a02:4780:0000:0001:ffff:1:2:3") && ip6("2a02:4780:0:1::a") !== ip6("2a02:4780:0:2::a"),
  ip6("2a02:4780:0:1::a"));
check("IPv4 address kept as is", ip6("85.12.0.4") === "85.12.0.4" && ip6("::ffff:85.12.0.4") === "85.12.0.4");

// ---------- daily ceiling for the whole free plan ----------
// free uses so far: A 3 + B 1 + C 3 + D 2 + V 1 = 10 (ceiling is 12)
const [{ c: freeToday }] = await db.sql`SELECT count(*)::int AS c FROM ai_usage WHERE free`;
check("Free uses counted so far = 10", freeToday === 10, `got ${freeToday}`);
await ask(v, "10.0.0.20");
const f = await signUp("10.0.0.21");
r = await ask(f, "10.0.0.21");
check("12th free use of the day allowed", r.status === 200);
const g = await signUp("10.0.0.22");
r = await ask(g, "10.0.0.22");
check("13th free use of the day blocked (free_busy 429)", r.status === 429 && r.data.error === "free_busy");

const p = await signUp("10.0.0.23");
await db.sql`INSERT INTO user_plans (user_id, plan, pro_until) VALUES (${p.id}, 'pro', NOW() + interval '30 days')`;
r = await ask(p, "10.0.0.9", { device: a.cookies.eduai_did });
check("Pro user is not affected (busy network, used device, full ceiling)", r.status === 200 && r.data.usage.plan === "pro");

await db.sql`UPDATE ai_usage SET created_at = NOW() - interval '2 days'`;
r = await ask(g, "10.0.0.22");
check("Next day the free ceiling resets", r.status === 200);
r = await ask(b, "10.0.0.2", { device: a.cookies.eduai_did });
check("...but the device limit stays (it is for all time)", r.status === 402 && r.data.error === "device_limit");

// ---------- sign-up rate limit (stored in Postgres) ----------
const statuses = [];
for (let i = 0; i < 6; i++) statuses.push((await signUp("10.0.0.50")).status);
check("5 sign-ups per network per hour, 6th gets 429", statuses.slice(0, 5).every((s) => s === 200) && statuses[5] === 429, statuses.join(","));
const [{ c: rl }] = await db.sql`SELECT count(*)::int AS c FROM "rateLimit"`;
check("Rate-limit counters are kept in the database", rl > 0);
r = await signUp("10.0.0.51");
check("Another network can still sign up", r.status === 200);

console.log(failures ? `\n${failures} FAILED` : "\nALL PASSED");
await db.pool.end().catch(() => {});
await localDb.stop();
process.exit(failures ? 1 : 0);

// Local test: Pro daily limit and "forgot password" flow (email captured, not sent).
import { NetlifyDB } from "@netlify/database-dev";

const localDb = new NetlifyDB();
const url = await localDb.start();
await localDb.applyMigrations("./netlify/database/migrations");
Object.assign(process.env, {
  NETLIFY_DB_URL: url,
  URL: "http://localhost:8888",
  ANTHROPIC_BASE_URL: "https://anthropic.test",
  ANTHROPIC_API_KEY: "test",
  MAIL_TRANSPORT: "json",
  PRO_DAILY_LIMIT: "2",
});

const realFetch = globalThis.fetch;
globalThis.fetch = async (input, init) => {
  const u = typeof input === "string" ? input : input.url;
  if (!u.startsWith("https://anthropic.test")) return realFetch(input, init);
  const body = JSON.parse(init.body);
  return Response.json({ id: "m", type: "message", role: "assistant", model: body.model, content: [{ type: "text", text: "Javob." }], stop_reason: "end_turn", stop_sequence: null, usage: { input_tokens: 1, output_tokens: 1 } });
};

const { auth, db } = await import("./netlify/lib/auth.mjs");
const { outbox } = await import("./netlify/lib/mail.mjs");
const teacher = (await import("./netlify/functions/teacher.mjs")).default;
const config = (await import("./netlify/functions/config.mjs")).default;

let failures = 0;
const check = (name, cond, extra = "") => {
  console.log(`${cond ? "PASS" : "FAIL"}  ${name}${extra ? "  — " + extra : ""}`);
  if (!cond) failures += 1;
};
const H = { "Content-Type": "application/json", Origin: "http://localhost:8888" };
const authCall = (path, body, method = "POST", cookie = "") =>
  auth.handler(new Request("http://localhost:8888/api/auth" + path, { method, headers: { ...H, Cookie: cookie }, body: body ? JSON.stringify(body) : undefined, redirect: "manual" }));
const cookieOf = (res) => res.headers.getSetCookie().map((c) => c.split(";")[0]).join("; ");

// ---------- Pro daily limit ----------
let r = await authCall("/sign-up/email", { name: "Pro User", email: "pro@example.com", password: "password123" });
const pro = { cookie: cookieOf(r), id: (await r.json()).user.id };
await db.sql`INSERT INTO user_plans (user_id, plan, pro_until) VALUES (${pro.id}, 'pro', NOW() + interval '30 days')`;
const ask = (cookie) => teacher(new Request("http://localhost:8888/api/teacher", { method: "POST", headers: { ...H, Cookie: cookie }, body: JSON.stringify({ messages: [{ role: "user", content: "Savol" }] }) }));

r = await ask(pro.cookie); let d = await r.json();
check("Pro request 1/2 allowed", r.status === 200 && d.usage.plan === "pro" && d.usage.today === 1 && d.usage.daily_limit === 2);
r = await ask(pro.cookie);
check("Pro request 2/2 allowed", r.status === 200);
r = await ask(pro.cookie); d = await r.json();
check("Pro request 3 blocked with daily_limit (429)", r.status === 429 && d.error === "daily_limit" && d.usage.daily_remaining === 0);

// yesterday's requests do not count toward today
await db.sql`UPDATE ai_usage SET created_at = NOW() - interval '2 days' WHERE user_id = ${pro.id}`;
r = await ask(pro.cookie);
check("Next day the Pro limit resets", r.status === 200);

// free plan still uses the total limit of 3
r = await authCall("/sign-up/email", { name: "Free User", email: "free@example.com", password: "password123" });
const free = cookieOf(r);
for (let i = 0; i < 3; i++) await ask(free);
r = await ask(free); d = await r.json();
check("Free plan: 4th request blocked with limit_reached (402)", r.status === 402 && d.error === "limit_reached");

// ---------- forgot password ----------
d = await (await config()).json();
check("Config reports password reset available", d.passwordReset === true);

r = await authCall("/sign-up/email", { name: "Ali", email: "ali@example.com", password: "old-password-1" });
r = await authCall("/request-password-reset", { email: "ali@example.com", redirectTo: "/reset" });
check("Reset request accepted", r.status === 200, `status=${r.status}`);
check("One email sent to the user", outbox.length === 1 && outbox[0].to === "ali@example.com" && outbox[0].subject.includes("parolni tiklash"));

r = await authCall("/request-password-reset", { email: "nobody@example.com", redirectTo: "/reset" });
check("Unknown email: same 200 answer, no email sent (no account leak)", r.status === 200 && outbox.length === 1);

const link = outbox[0].text.match(/https?:\/\/\S+/)[0];
const linkRes = await auth.handler(new Request(link, { headers: { Origin: "http://localhost:8888" }, redirect: "manual" }));
const location = linkRes.headers.get("location") || "";
const token = new URL(location, "http://localhost:8888").searchParams.get("token");
check("Email link redirects to /reset with a token", linkRes.status === 302 && new URL(location, "http://localhost:8888").pathname === "/reset" && !!token, location);

r = await authCall("/reset-password", { newPassword: "new-password-2", token });
check("New password saved", r.status === 200);

r = await authCall("/sign-in/email", { email: "ali@example.com", password: "new-password-2" });
check("Sign in with the new password works", r.status === 200);
r = await authCall("/sign-in/email", { email: "ali@example.com", password: "old-password-1" });
check("Old password no longer works", r.status === 401);
r = await authCall("/reset-password", { newPassword: "another-pass-3", token });
check("Reset link cannot be used twice", r.status === 400);

console.log(failures ? `\n${failures} FAILED` : "\nALL PASSED");
await db.pool.end().catch(() => {});
await localDb.stop();
process.exit(failures ? 1 : 0);

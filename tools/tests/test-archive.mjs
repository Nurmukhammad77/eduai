// Local test: archive (teacher + pdf saving), ownership, deletion, profile.
import { NetlifyDB } from "@netlify/database-dev";

const localDb = new NetlifyDB();
const url = await localDb.start();
await localDb.applyMigrations("./netlify/database/migrations");
Object.assign(process.env, {
  NETLIFY_DB_URL: url,
  URL: "http://localhost:8888",
  ANTHROPIC_BASE_URL: "https://anthropic.test",
  ANTHROPIC_API_KEY: "test",
});

// Simulated Claude API
const realFetch = globalThis.fetch;
globalThis.fetch = async (input, init) => {
  const u = typeof input === "string" ? input : input.url;
  if (!u.startsWith("https://anthropic.test")) return realFetch(input, init);
  const body = JSON.parse(init.body);
  const structured = !!body.output_config?.format;
  const text = structured
    ? JSON.stringify({ title: "Fotosintez", summary: "Qisqa.", key_points: ["A", "B"], terms: [{ term: "Xlorofill", definition: "Yashil modda" }], conclusion: "Xulosa." })
    : "Sodda javob.";
  return Response.json({ id: "msg_1", type: "message", role: "assistant", model: body.model, content: [{ type: "text", text }], stop_reason: "end_turn", stop_sequence: null, usage: { input_tokens: 1, output_tokens: 1 } });
};

const { auth, db } = await import("./netlify/lib/auth.mjs");
const teacher = (await import("./netlify/functions/teacher.mjs")).default;
const pdf = (await import("./netlify/functions/pdf.mjs")).default;
const archive = (await import("./netlify/functions/archive.mjs")).default;
const profile = (await import("./netlify/functions/profile.mjs")).default;
const { markPaid } = await import("./netlify/lib/payments.mjs");

let failures = 0;
const check = (name, cond, extra = "") => {
  console.log(`${cond ? "PASS" : "FAIL"}  ${name}${extra ? "  — " + extra : ""}`);
  if (!cond) failures += 1;
};

async function signUp(email) {
  const res = await auth.handler(new Request("http://localhost:8888/api/auth/sign-up/email", {
    method: "POST",
    headers: { "Content-Type": "application/json", Origin: "http://localhost:8888" },
    body: JSON.stringify({ name: "Test User", email, password: "password123" }),
  }));
  const cookie = res.headers.getSetCookie().map((c) => c.split(";")[0]).join("; ");
  const data = await res.json();
  return { cookie, id: data.user.id };
}
const call = (fn, path, cookie, opts = {}) =>
  fn(new Request("http://localhost:8888" + path, { ...opts, headers: { ...(opts.headers || {}), Cookie: cookie, Origin: "http://localhost:8888" } }));

const a = await signUp("a@example.com");
const b = await signUp("b@example.com");
check("Two test users signed up", a.cookie && b.cookie && a.id !== b.id);

// Teacher saves conversation
let r = await call(teacher, "/api/teacher", a.cookie, { method: "POST", headers: { "Content-Type": "application/json" }, body: JSON.stringify({ messages: [{ role: "user", content: "Fotosintez nima?" }] }) });
let d = await r.json();
check("Teacher reply + new conversation id", r.status === 200 && d.reply === "Sodda javob." && Number.isInteger(d.conversation_id));
const convId = d.conversation_id;

r = await call(teacher, "/api/teacher", a.cookie, { method: "POST", headers: { "Content-Type": "application/json" }, body: JSON.stringify({ conversation_id: convId, messages: [{ role: "user", content: "Fotosintez nima?" }, { role: "assistant", content: "Sodda javob." }, { role: "user", content: "Misol bering" }] }) });
d = await r.json();
check("Follow-up stays in same conversation", d.conversation_id === convId);

r = await call(teacher, "/api/teacher", b.cookie, { method: "POST", headers: { "Content-Type": "application/json" }, body: JSON.stringify({ conversation_id: convId, messages: [{ role: "user", content: "Salom" }] }) });
d = await r.json();
check("Other user cannot append to someone else's conversation", d.conversation_id !== convId);

r = await call(archive, "/api/archive", a.cookie);
d = await r.json();
check("Archive lists 1 conversation with 2 questions", d.conversations.length === 1 && d.conversations[0].questions === 2 && d.conversations[0].title === "Fotosintez nima?");

r = await call(archive, `/api/archive/conversation?id=${convId}`, a.cookie);
d = await r.json();
check("Conversation has 4 messages in order", d.messages.length === 4 && d.messages[0].role === "user" && d.messages[3].content === "Sodda javob.");

r = await call(archive, `/api/archive/conversation?id=${convId}`, b.cookie);
check("Other user gets 404 for the conversation", r.status === 404);

// PDF saves document (Blobs is unavailable locally, so the original file is not stored here)
const fd = new FormData();
fd.append("file", new File(["Fotosintez — o'simliklar oziq tayyorlaydi."], "dars.txt", { type: "text/plain" }));
r = await call(pdf, "/api/pdf", a.cookie, { method: "POST", body: fd });
d = await r.json();
check("PDF notes returned + document id", r.status === 200 && d.notes?.title === "Fotosintez" && Number.isInteger(d.document_id), `status=${r.status}`);
const docId = d.document_id;

r = await call(archive, "/api/archive", a.cookie);
d = await r.json();
check("Archive lists the document", d.documents.length === 1 && d.documents[0].filename === "dars.txt" && d.documents[0].title === "Fotosintez");

r = await call(archive, `/api/archive/document?id=${docId}`, a.cookie);
d = await r.json();
check("Document notes can be reopened", d.document?.notes?.key_points?.length === 2);

r = await call(archive, `/api/archive/document?id=${docId}`, b.cookie);
check("Other user gets 404 for the document", r.status === 404);
r = await call(archive, `/api/archive/file?id=${docId}`, b.cookie);
check("Other user cannot download the file", r.status === 404);

// Profile
r = await call(profile, "/api/profile", a.cookie);
d = await r.json();
check("Profile: user, password login, free plan, counts", d.user.email === "a@example.com" && d.login_methods.includes("password") && d.subscription.plan === "free" && d.counts.conversations === 1 && d.counts.documents === 1);

const [pay] = await db.sql`INSERT INTO payments (user_id, provider, amount, days, status) VALUES (${a.id}, 'click', 49000, 30, 'pending') RETURNING id`;
await markPaid(pay.id);
r = await call(profile, "/api/profile", a.cookie);
d = await r.json();
const days = (Date.parse(d.subscription.pro_until) - Date.now()) / 86400000;
check("Profile after payment: Pro, until date, last payment, history", d.subscription.plan === "pro" && days > 29.9 && d.subscription.last_payment?.provider === "click" && d.payments.length === 1 && d.payments[0].status === "paid");

// Deletion
r = await call(archive, `/api/archive/conversation?id=${convId}`, b.cookie, { method: "DELETE" });
check("Other user cannot delete the conversation", r.status === 404);
r = await call(archive, `/api/archive/conversation?id=${convId}`, a.cookie, { method: "DELETE" });
r = await call(archive, `/api/archive/document?id=${docId}`, a.cookie, { method: "DELETE" });
r = await call(archive, "/api/archive", a.cookie);
d = await r.json();
const [{ n }] = await db.sql`SELECT count(*)::int AS n FROM conversation_messages WHERE conversation_id = ${convId}`;
check("Owner deleted both; messages removed too", d.conversations.length === 0 && d.documents.length === 0 && n === 0);

r = await call(archive, "/api/archive", "");
check("Archive without login is 401", r.status === 401);

console.log(failures ? `\n${failures} FAILED` : "\nALL PASSED");
await db.pool.end().catch(() => {});
await localDb.stop();
process.exit(failures ? 1 : 0);

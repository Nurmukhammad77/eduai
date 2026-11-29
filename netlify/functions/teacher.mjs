// /api/teacher
//   GET  -> the signed-in user's plan and remaining free uses
//   POST -> { messages: [{ role, content }] } -> AI Teacher reply
import { db } from "../lib/auth.mjs";
import { MODEL, client, json, readJson, requireUser, runAi } from "../lib/ai.mjs";
import { readUsage } from "../lib/usage.mjs";

const MAX_MESSAGES = 12;
const MAX_MESSAGE_CHARS = 4000;
const MAX_TOTAL_CHARS = 24000;

const SYSTEM = `You are the AI Teacher inside EDUAI, a study platform for school and university students in Uzbekistan.

Reply in Uzbek (Latin script). If the student writes in another language, reply in that language.

How to teach:
- Explain in simple, everyday words. If you must use a term, define it in a few words.
- Give one or two short, concrete examples. For maths and science, show the steps.
- Keep replies easy to read on a phone: usually under 250 words. Go longer only when the student asks for more detail.
- When the student gives an answer or their own solution, check it: say clearly whether it is right, point to the exact mistake if it is not, and show the correct reasoning.
- When it helps learning, finish with one short practice question.

Formatting: plain text in short paragraphs. You may use **bold** for key terms and lines starting with "- " or "1. " for lists. Do not use headings, tables, LaTeX or code blocks unless the student asks for code. Write formulas inline, for example a^2 + b^2 = c^2.

If a question has nothing to do with studying, answer briefly and kindly, then steer back to learning.`;

function parseMessages(body) {
  if (!body || !Array.isArray(body.messages)) return null;
  let messages = body.messages.slice(-MAX_MESSAGES);
  while (messages.length && messages[0]?.role !== "user") messages = messages.slice(1);
  if (!messages.length) return null;

  let total = 0;
  const clean = [];
  for (const m of messages) {
    if (!m || (m.role !== "user" && m.role !== "assistant") || typeof m.content !== "string") return null;
    const content = m.content.trim();
    if (!content || content.length > MAX_MESSAGE_CHARS) return null;
    total += content.length;
    clean.push({ role: m.role, content });
  }
  if (total > MAX_TOTAL_CHARS || clean[clean.length - 1].role !== "user") return null;
  return clean;
}

export default async (req) => {
  const { user, error } = await requireUser(req);
  if (error) return error;

  if (req.method === "GET") return json(200, await readUsage(user.id));
  if (req.method !== "POST") return json(405, { error: "method_not_allowed" });

  const body = await readJson(req);
  const messages = parseMessages(body);
  if (!messages) return json(400, { error: "invalid_messages" });

  const run = await runAi(user.id, "teacher", req, async () => {
    const response = await client.messages.create({
      model: MODEL,
      max_tokens: 16000,
      output_config: { effort: "low" },
      system: SYSTEM,
      messages,
    });
    const reply = response.content
      .filter((block) => block.type === "text")
      .map((block) => block.text)
      .join("\n")
      .trim();
    return { response, result: reply || null };
  });
  if (!run.ok) return run.res;

  const question = messages[messages.length - 1].content;
  const conversationId = await saveExchange(user.id, body.conversation_id, messages[0].content, question, run.result);
  return json(200, { reply: run.result, usage: run.usage, conversation_id: conversationId });
};

// Archives the question and the answer. Failing to save never hides the answer.
async function saveExchange(userId, requestedId, firstQuestion, question, reply) {
  try {
    let id = Number(requestedId);
    if (Number.isInteger(id) && id > 0) {
      const [own] = await db.sql`SELECT id FROM conversations WHERE id = ${id} AND user_id = ${userId}`;
      if (!own) id = null;
    } else {
      id = null;
    }
    if (!id) {
      const title = firstQuestion.replace(/\s+/g, " ").trim().slice(0, 80) || "Suhbat";
      [{ id }] = await db.sql`INSERT INTO conversations (user_id, title) VALUES (${userId}, ${title}) RETURNING id`;
    }
    await db.sql`INSERT INTO conversation_messages (conversation_id, role, content)
                 VALUES (${id}, 'user', ${question}), (${id}, 'assistant', ${reply})`;
    await db.sql`UPDATE conversations SET updated_at = NOW() WHERE id = ${id}`;
    return Number(id); // BIGSERIAL ids arrive from Postgres as strings
  } catch (error) {
    console.error("[teacher] archive save failed:", error);
    return null;
  }
}

export const config = { path: "/api/teacher" };

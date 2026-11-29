// /api/quiz         POST { topic? | material?, count } -> multiple-choice test with explanations
// /api/quiz/result  POST { topic, score, total }       -> saves a finished test (no AI use)
import { z } from "zod";
import { zodOutputFormat } from "@anthropic-ai/sdk/helpers/zod";
import { db } from "../lib/auth.mjs";
import { MODEL, client, json, readJson, readSource, requireUser, runAi } from "../lib/ai.mjs";

const Quiz = z.object({
  title: z.string(),
  questions: z.array(
    z.object({
      question: z.string(),
      options: z.array(z.string()),
      answer_index: z.number().int(),
      explanation: z.string(),
    }),
  ),
});

const SYSTEM = `You write multiple-choice tests for students in Uzbekistan. Write everything in Uzbek (Latin script).

Rules for each question:
- Exactly 4 options, with exactly one correct answer. answer_index is the 0-based index of the correct option.
- Wrong options must be plausible mistakes a student could really make, not obviously silly.
- Vary the position of the correct answer across questions.
- explanation: 1-3 sentences saying why the correct answer is right and what the common mistake is.

Cover different parts of the material rather than asking the same thing twice. Mix easy recall questions with a few that need understanding.
When study material is given, base every question on it. When only a topic is given, use well-established school or university knowledge.
title: a short name for the test (the topic).`;

async function saveResult(userId, body) {
  const topic = typeof body?.topic === "string" ? body.topic.trim().slice(0, 200) : "";
  const score = Number(body?.score);
  const total = Number(body?.total);
  if (!topic || !Number.isInteger(score) || !Number.isInteger(total) || total < 1 || total > 50 || score < 0 || score > total) {
    return json(400, { error: "invalid_result" });
  }
  await db.sql`INSERT INTO quiz_results (user_id, topic, score, total) VALUES (${userId}, ${topic}, ${score}, ${total})`;
  return json(201, { ok: true });
}

export default async (req) => {
  const { user, error } = await requireUser(req);
  if (error) return error;
  if (req.method !== "POST") return json(405, { error: "method_not_allowed" });

  const body = await readJson(req);
  if (!body) return json(400, { error: "invalid_json" });

  if (new URL(req.url).pathname.endsWith("/result")) return saveResult(user.id, body);

  const source = readSource(body);
  if (source.error) return json(400, { error: source.error });
  const count = [5, 10].includes(Number(body.count)) ? Number(body.count) : 5;

  const run = await runAi(user.id, "quiz", req, async () => {
    const response = await client.messages.parse({
      model: MODEL,
      max_tokens: 16000,
      output_config: { effort: "low", format: zodOutputFormat(Quiz) },
      system: SYSTEM,
      messages: [{ role: "user", content: `${source.prompt}\n\nWrite a test with ${count} questions.` }],
    });
    const quiz = response.parsed_output;
    if (!quiz) return { response, result: null };
    const questions = quiz.questions.filter(
      (q) => q.options.length === 4 && q.answer_index >= 0 && q.answer_index < 4,
    );
    return { response, result: questions.length ? { title: quiz.title, questions } : null };
  });
  if (!run.ok) return run.res;

  return json(200, { quiz: run.result, usage: run.usage });
};

export const config = { path: ["/api/quiz", "/api/quiz/result"] };

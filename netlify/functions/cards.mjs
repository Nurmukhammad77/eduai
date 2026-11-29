// Smart Flashcards
//   GET  /api/cards              -> the user's decks with due/learned counts
//   GET  /api/cards/deck?id=N    -> cards due now in one deck (?all=1 for every card)
//   POST /api/cards              -> { topic? | material?, count } -> AI creates a new deck
//   POST /api/cards/review       -> { card_id, grade: again|hard|good|easy } -> reschedules the card
import { z } from "zod";
import { zodOutputFormat } from "@anthropic-ai/sdk/helpers/zod";
import { db } from "../lib/auth.mjs";
import { MODEL, client, json, readJson, readSource, requireUser, runAi } from "../lib/ai.mjs";

const Deck = z.object({
  title: z.string(),
  cards: z.array(z.object({ front: z.string(), back: z.string() })),
});

const SYSTEM = `You make flashcards for students in Uzbekistan. Write everything in Uzbek (Latin script); for language-learning material, keep the foreign words in their own language.

Each card tests one fact or idea:
- front: a short question, term or prompt (under 120 characters).
- back: the answer in 1-2 short sentences (under 250 characters).
Cover the most important points first and do not repeat the same fact on two cards.
When study material is given, use only facts from it. When only a topic is given, use well-established knowledge.
title: a short name for the deck.`;

const DAY = 24 * 60 * 60 * 1000;

// Simple spaced repetition (SM-2 style): the better the student knew the card,
// the longer until it comes back.
function schedule(card, grade) {
  let interval = card.interval_days;
  let ease = card.ease;
  let wait;
  if (grade === "again") {
    interval = 0;
    ease = Math.max(1.3, ease - 0.2);
    wait = 10 * 60 * 1000; // see it again in 10 minutes
  } else if (grade === "hard") {
    interval = Math.max(1, Math.round(interval * 1.2));
    ease = Math.max(1.3, ease - 0.15);
    wait = interval * DAY;
  } else if (grade === "good") {
    interval = interval === 0 ? 1 : interval === 1 ? 3 : Math.round(interval * ease);
    wait = interval * DAY;
  } else {
    interval = interval === 0 ? 3 : Math.round(interval * ease * 1.3);
    ease = Math.min(3, ease + 0.15);
    wait = interval * DAY;
  }
  return { interval, ease, dueAt: new Date(Date.now() + wait) };
}

async function listDecks(userId) {
  const decks = await db.sql`
    SELECT d.id, d.title, d.created_at,
           count(c.id)::int AS total,
           count(c.id) FILTER (WHERE c.due_at <= NOW())::int AS due,
           count(c.id) FILTER (WHERE c.interval_days >= 7)::int AS learned
    FROM decks d
    LEFT JOIN cards c ON c.deck_id = d.id
    WHERE d.user_id = ${userId}
    GROUP BY d.id
    ORDER BY d.created_at DESC
  `;
  return json(200, { decks });
}

async function deckCards(userId, url) {
  const id = Number(url.searchParams.get("id"));
  if (!Number.isInteger(id)) return json(400, { error: "invalid_deck" });
  const [deck] = await db.sql`SELECT id, title FROM decks WHERE id = ${id} AND user_id = ${userId}`;
  if (!deck) return json(404, { error: "not_found" });
  const all = url.searchParams.get("all") === "1";
  const cards = all
    ? await db.sql`SELECT id, front, back, interval_days, due_at FROM cards WHERE deck_id = ${id} ORDER BY id`
    : await db.sql`SELECT id, front, back, interval_days, due_at FROM cards
                   WHERE deck_id = ${id} AND due_at <= NOW() ORDER BY due_at LIMIT 50`;
  return json(200, { deck, cards });
}

async function review(userId, body) {
  const cardId = Number(body?.card_id);
  const grade = body?.grade;
  if (!Number.isInteger(cardId) || !["again", "hard", "good", "easy"].includes(grade)) {
    return json(400, { error: "invalid_review" });
  }
  const [card] = await db.sql`SELECT id, interval_days, ease FROM cards WHERE id = ${cardId} AND user_id = ${userId}`;
  if (!card) return json(404, { error: "not_found" });

  const next = schedule(card, grade);
  await db.sql`
    UPDATE cards
    SET interval_days = ${next.interval}, ease = ${next.ease}, due_at = ${next.dueAt},
        reps = reps + 1, last_reviewed_at = NOW()
    WHERE id = ${cardId}
  `;
  await db.sql`INSERT INTO card_reviews (card_id, user_id, grade) VALUES (${cardId}, ${userId}, ${grade})`;
  return json(200, { interval_days: next.interval, due_at: next.dueAt });
}

async function createDeck(userId, body, req) {
  const source = readSource(body);
  if (source.error) return json(400, { error: source.error });
  const count = [10, 15, 20].includes(Number(body.count)) ? Number(body.count) : 10;

  const run = await runAi(userId, "cards", req, async () => {
    const response = await client.messages.parse({
      model: MODEL,
      max_tokens: 16000,
      output_config: { effort: "low", format: zodOutputFormat(Deck) },
      system: SYSTEM,
      messages: [{ role: "user", content: `${source.prompt}\n\nMake ${count} flashcards.` }],
    });
    const deck = response.parsed_output;
    const cards = (deck?.cards || [])
      .map((c) => ({ front: c.front.trim(), back: c.back.trim() }))
      .filter((c) => c.front && c.back);
    return { response, result: cards.length ? { title: deck.title.trim().slice(0, 200) || "Kartochkalar", cards } : null };
  });
  if (!run.ok) return run.res;

  const conn = await db.pool.connect();
  try {
    await conn.query("BEGIN");
    const { rows } = await conn.query(
      "INSERT INTO decks (user_id, title) VALUES ($1, $2) RETURNING id, title",
      [userId, run.result.title],
    );
    const deck = rows[0];
    for (const c of run.result.cards) {
      await conn.query("INSERT INTO cards (deck_id, user_id, front, back) VALUES ($1, $2, $3, $4)", [
        deck.id,
        userId,
        c.front,
        c.back,
      ]);
    }
    await conn.query("COMMIT");
    return json(201, { deck: { ...deck, total: run.result.cards.length }, usage: run.usage });
  } catch (e) {
    await conn.query("ROLLBACK").catch(() => {});
    console.error("[cards] saving deck failed:", e);
    return json(500, { error: "save_failed" });
  } finally {
    conn.release();
  }
}

export default async (req) => {
  const { user, error } = await requireUser(req);
  if (error) return error;
  const url = new URL(req.url);

  if (req.method === "GET") {
    return url.pathname.endsWith("/deck") ? deckCards(user.id, url) : listDecks(user.id);
  }
  if (req.method === "POST") {
    const body = await readJson(req);
    if (!body) return json(400, { error: "invalid_json" });
    return url.pathname.endsWith("/review") ? review(user.id, body) : createDeck(user.id, body, req);
  }
  return json(405, { error: "method_not_allowed" });
};

export const config = { path: ["/api/cards", "/api/cards/deck", "/api/cards/review"] };

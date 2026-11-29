// Shared helpers for the AI features: Claude client, auth check, and the
// reserve -> call -> refund-on-failure flow.
import Anthropic from "@anthropic-ai/sdk";
import { auth } from "./auth.mjs";
import { clientIp, deviceId } from "./client.mjs";
import { readUsage, refundUse, reserveUse } from "./usage.mjs";

export const MODEL = "claude-opus-5-5";

// Netlify AI Gateway injects ANTHROPIC_API_KEY / ANTHROPIC_BASE_URL at runtime.
// One attempt with a 50 s timeout keeps us inside the 60 s function limit.
export const client = new Anthropic({ timeout: 50_000, maxRetries: 0 });

export const json = (status, body) => Response.json(body, { status });

// Returns the signed-in user, or a 401 Response.
export async function requireUser(req) {
  const session = await auth.api.getSession({ headers: req.headers });
  if (!session) return { error: json(401, { error: "unauthorized" }) };
  return { user: session.user };
}

export function aiConfigured() {
  return Boolean(process.env.ANTHROPIC_BASE_URL || process.env.ANTHROPIC_API_KEY);
}

// Runs one AI request for a feature, counting it against the free limit.
// `call` performs the Claude request and returns { response, result } where
// `result` is what the feature wants to send back (or null if unusable).
// `req` identifies the browser and network for the free-plan guards.
// Resolves to { ok: true, result, usage } or { ok: false, res: Response }.
export async function runAi(userId, feature, req, call) {
  if (!aiConfigured()) return { ok: false, res: json(503, { error: "ai_not_configured" }) };

  const reservation = await reserveUse(userId, feature, { device: deviceId(req), ip: clientIp(req) });
  if (!reservation.allowed) {
    const status = ["daily_limit", "network_limit", "free_busy"].includes(reservation.reason) ? 429 : 402;
    return { ok: false, res: json(status, { error: reservation.reason, usage: reservation.usage }) };
  }

  try {
    const { response, result } = await call();
    if (response.stop_reason === "refusal") {
      await refundUse(reservation.id);
      return { ok: false, res: json(422, { error: "refused", usage: await readUsage(userId) }) };
    }
    if (response.stop_reason === "max_tokens" || result == null) {
      await refundUse(reservation.id);
      return { ok: false, res: json(502, { error: "incomplete", usage: await readUsage(userId) }) };
    }
    return { ok: true, result, usage: reservation.usage };
  } catch (error) {
    await refundUse(reservation.id);
    if (error instanceof Anthropic.RateLimitError) {
      console.error(`[${feature}] AI rate limited:`, error.message);
      return { ok: false, res: json(429, { error: "busy" }) };
    }
    if (error instanceof Anthropic.BadRequestError) {
      console.error(`[${feature}] AI bad request:`, error.message);
      return { ok: false, res: json(400, { error: "ai_bad_request" }) };
    }
    if (error instanceof Anthropic.APIError) {
      console.error(`[${feature}] AI API error ${error.status}:`, error.message);
    } else {
      console.error(`[${feature}] AI request failed:`, error);
    }
    return { ok: false, res: json(502, { error: "ai_failed" }) };
  }
}

// Reads the JSON body; returns null when it is missing or malformed.
export async function readJson(req, maxBytes = 64_000) {
  if (Number(req.headers.get("content-length") || 0) > maxBytes) return null;
  try {
    const data = await req.json();
    return data && typeof data === "object" ? data : null;
  } catch {
    return null;
  }
}

// Study material sent by the student: either a short topic or a pasted text.
export function readSource(body, { maxMaterial = 30_000 } = {}) {
  const topic = typeof body.topic === "string" ? body.topic.trim() : "";
  const material = typeof body.material === "string" ? body.material.trim() : "";
  if (material) {
    if (material.length > maxMaterial) return { error: "too_long" };
    return { prompt: `Study material:\n<material>\n${material}\n</material>` };
  }
  if (topic && topic.length <= 200) return { prompt: `Topic: ${topic}` };
  return { error: "missing_source" };
}

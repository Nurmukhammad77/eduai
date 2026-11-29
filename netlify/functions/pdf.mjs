// /api/pdf  POST multipart/form-data { file, focus? } -> study notes for a PDF, Word or text file
import mammoth from "mammoth";
import { z } from "zod";
import { zodOutputFormat } from "@anthropic-ai/sdk/helpers/zod";
import { randomUUID } from "node:crypto";
import { db } from "../lib/auth.mjs";
import { MODEL, client, json, requireUser, runAi } from "../lib/ai.mjs";
import { files } from "../lib/files.mjs";

const MAX_FILE_BYTES = 4 * 1024 * 1024; // Netlify functions accept request bodies up to ~6 MB
const MAX_TEXT_CHARS = 150_000;

const Notes = z.object({
  title: z.string(),
  summary: z.string(),
  key_points: z.array(z.string()),
  terms: z.array(z.object({ term: z.string(), definition: z.string() })),
  conclusion: z.string(),
});

const SYSTEM = `You turn study materials into clear study notes for students in Uzbekistan.

Write every field in Uzbek (Latin script), even when the document is in another language. Keep technical terms recognisable: you may add the original term in brackets.

Use only information that is in the document. Do not add facts it does not contain.

Fields:
- title: a short title for the material.
- summary: a short overview in 3-5 sentences.
- key_points: the 5-8 most important ideas, each one or two sentences, in the order they appear.
- terms: up to 10 key terms with a one-sentence definition each, taken from the document.
- conclusion: the main takeaway in 2-3 sentences.

If the document has almost no readable text, say so in the summary and leave key_points and terms empty.`;

function kindOf(file) {
  const name = (file.name || "").toLowerCase();
  if (file.type === "application/pdf" || name.endsWith(".pdf")) return "pdf";
  if (name.endsWith(".docx")) return "docx";
  if (file.type.startsWith("text/") || name.endsWith(".txt") || name.endsWith(".md")) return "text";
  return null;
}

export default async (req) => {
  const { user, error } = await requireUser(req);
  if (error) return error;
  if (req.method !== "POST") return json(405, { error: "method_not_allowed" });

  if (Number(req.headers.get("content-length") || 0) > MAX_FILE_BYTES + 64_000) {
    return json(413, { error: "file_too_large" });
  }

  let form;
  try {
    form = await req.formData();
  } catch {
    return json(400, { error: "invalid_form" });
  }
  const file = form.get("file");
  if (!file || typeof file === "string") return json(400, { error: "missing_file" });
  if (file.size > MAX_FILE_BYTES) return json(413, { error: "file_too_large" });

  const kind = kindOf(file);
  if (!kind) return json(415, { error: "unsupported_type" });

  const focus = String(form.get("focus") || "").trim().slice(0, 300);
  const task = focus
    ? `Make study notes for this document. The student wants to focus on: ${focus}`
    : "Make study notes for this document.";

  const buffer = Buffer.from(await file.arrayBuffer());
  let content;
  if (kind === "pdf") {
    content = [
      { type: "document", source: { type: "base64", media_type: "application/pdf", data: buffer.toString("base64") } },
      { type: "text", text: task },
    ];
  } else {
    let text;
    try {
      text = kind === "docx" ? (await mammoth.extractRawText({ buffer })).value : buffer.toString("utf8");
    } catch (e) {
      console.error("[pdf] could not read file:", e);
      return json(422, { error: "unreadable_file" });
    }
    text = text.trim();
    if (!text) return json(422, { error: "empty_file" });
    if (text.length > MAX_TEXT_CHARS) return json(413, { error: "text_too_long" });
    content = `<document>\n${text}\n</document>\n\n${task}`;
  }

  const run = await runAi(user.id, "pdf", req, async () => {
    const response = await client.messages.parse({
      model: MODEL,
      max_tokens: 16000,
      output_config: { effort: "low", format: zodOutputFormat(Notes) },
      system: SYSTEM,
      messages: [{ role: "user", content }],
    });
    return { response, result: response.parsed_output };
  });
  if (!run.ok) return run.res;

  const documentId = await saveDocument(user.id, file, buffer, run.result);
  return json(200, { notes: run.result, usage: run.usage, document_id: documentId });
};

// Archives the notes and the original file. Failing to save never hides the notes.
async function saveDocument(userId, file, buffer, notes) {
  let blobKey = `${userId}/${randomUUID()}`;
  try {
    await files().set(blobKey, buffer, { metadata: { filename: file.name, type: file.type } });
  } catch (error) {
    console.error("[pdf] file save failed:", error);
    blobKey = null;
  }
  try {
    const filename = String(file.name || "fayl").slice(0, 255);
    const [row] = await db.sql`
      INSERT INTO documents (user_id, filename, mime, size_bytes, blob_key, notes)
      VALUES (${userId}, ${filename}, ${file.type || null}, ${file.size}, ${blobKey}, ${JSON.stringify(notes)}::jsonb)
      RETURNING id`;
    return Number(row.id); // BIGSERIAL ids arrive from Postgres as strings
  } catch (error) {
    console.error("[pdf] archive save failed:", error);
    if (blobKey) await files().delete(blobKey).catch(() => {});
    return null;
  }
}

export const config = { path: "/api/pdf" };

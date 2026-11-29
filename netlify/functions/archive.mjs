// Archive of the signed-in student's AI Teacher conversations and Smart PDF files.
//   GET    /api/archive                      -> lists
//   GET    /api/archive/conversation?id=N    -> one conversation with messages
//   GET    /api/archive/document?id=N        -> one document with its notes
//   GET    /api/archive/file?id=N            -> download the original uploaded file
//   DELETE /api/archive/conversation?id=N | /api/archive/document?id=N
import { db } from "../lib/auth.mjs";
import { json, requireUser } from "../lib/ai.mjs";
import { files } from "../lib/files.mjs";

async function lists(userId) {
  const [conversations, documents] = await Promise.all([
    db.sql`SELECT c.id, c.title, c.created_at, c.updated_at,
                  (SELECT count(*)::int FROM conversation_messages m WHERE m.conversation_id = c.id AND m.role = 'user') AS questions
           FROM conversations c WHERE c.user_id = ${userId}
           ORDER BY c.updated_at DESC LIMIT 200`,
    db.sql`SELECT id, filename, size_bytes, created_at, notes->>'title' AS title, (blob_key IS NOT NULL) AS has_file
           FROM documents WHERE user_id = ${userId}
           ORDER BY created_at DESC LIMIT 200`,
  ]);
  return json(200, { conversations, documents });
}

export default async (req) => {
  const { user, error } = await requireUser(req);
  if (error) return error;

  const url = new URL(req.url);
  const kind = url.pathname.split("/").pop(); // archive | conversation | document | file
  const id = Number(url.searchParams.get("id"));

  if (req.method === "GET" && kind === "archive") return lists(user.id);
  if (kind !== "archive" && !Number.isInteger(id)) return json(400, { error: "invalid_id" });

  if (kind === "conversation") {
    const [conv] = await db.sql`SELECT id, title, created_at, updated_at FROM conversations WHERE id = ${id} AND user_id = ${user.id}`;
    if (!conv) return json(404, { error: "not_found" });
    if (req.method === "DELETE") {
      await db.sql`DELETE FROM conversations WHERE id = ${id}`;
      return json(200, { ok: true });
    }
    const messages = await db.sql`
      SELECT role, content, created_at FROM conversation_messages WHERE conversation_id = ${id} ORDER BY id`;
    return json(200, { conversation: conv, messages });
  }

  if (kind === "document" || kind === "file") {
    const [doc] = await db.sql`SELECT * FROM documents WHERE id = ${id} AND user_id = ${user.id}`;
    if (!doc) return json(404, { error: "not_found" });

    if (req.method === "DELETE" && kind === "document") {
      await db.sql`DELETE FROM documents WHERE id = ${id}`;
      if (doc.blob_key) await files().delete(doc.blob_key).catch((e) => console.error("[archive] blob delete failed:", e));
      return json(200, { ok: true });
    }
    if (kind === "document") {
      return json(200, {
        document: { id: doc.id, filename: doc.filename, size_bytes: doc.size_bytes, created_at: doc.created_at, has_file: !!doc.blob_key, notes: doc.notes },
      });
    }
    // kind === "file": the original upload
    if (!doc.blob_key) return json(404, { error: "file_not_stored" });
    const data = await files().get(doc.blob_key, { type: "arrayBuffer" });
    if (data === null) return json(404, { error: "file_not_found" });
    const safeName = doc.filename.replace(/["\\\r\n]/g, "_");
    return new Response(data, {
      headers: {
        "Content-Type": doc.mime || "application/octet-stream",
        "Content-Disposition": `attachment; filename="${safeName.replace(/[^\x20-\x7E]/g, "_")}"; filename*=UTF-8''${encodeURIComponent(doc.filename)}`,
        "Cache-Control": "private, no-store",
        "X-Content-Type-Options": "nosniff",
      },
    });
  }

  return json(405, { error: "method_not_allowed" });
};

export const config = {
  path: ["/api/archive", "/api/archive/conversation", "/api/archive/document", "/api/archive/file"],
};

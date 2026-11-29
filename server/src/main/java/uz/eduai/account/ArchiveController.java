package uz.eduai.account;

import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import java.util.Map;

import org.springframework.http.CacheControl;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import uz.eduai.auth.AuthUser;
import uz.eduai.core.ApiException;
import uz.eduai.core.Db;

/**
 * Archive of the student's AI Teacher conversations and Smart PDF files.
 *   GET    /api/archive                      -> lists
 *   GET    /api/archive/conversation?id=N    -> one conversation with messages
 *   GET    /api/archive/document?id=N        -> one document with its notes
 *   GET    /api/archive/file?id=N            -> download the original uploaded file
 *   DELETE /api/archive/conversation?id=N | /api/archive/document?id=N
 */
@RestController
@RequestMapping("/api/archive")
public class ArchiveController {

    private final Db db;

    public ArchiveController(Db db) {
        this.db = db;
    }

    @GetMapping
    public Map<String, Object> lists(AuthUser user) {
        return Map.of(
                "conversations", db.rows("""
                        SELECT c.id, c.title, c.created_at, c.updated_at,
                               (SELECT count(*)::int FROM conversation_messages m
                                WHERE m.conversation_id = c.id AND m.role = 'user') AS questions
                        FROM conversations c WHERE c.user_id = ?
                        ORDER BY c.updated_at DESC LIMIT 200""", user.id()),
                "documents", db.rows("""
                        SELECT id, filename, size_bytes, created_at, notes->>'title' AS title, (blob_key IS NOT NULL) AS has_file
                        FROM documents WHERE user_id = ?
                        ORDER BY created_at DESC LIMIT 200""", user.id()));
    }

    @GetMapping("/conversation")
    public Map<String, Object> conversation(AuthUser user, @RequestParam("id") String id) {
        Map<String, Object> conv = ownConversation(user, id);
        return Map.of("conversation", conv, "messages", db.rows("""
                SELECT role, content, created_at FROM conversation_messages
                WHERE conversation_id = ? ORDER BY id""", conv.get("id")));
    }

    @DeleteMapping("/conversation")
    public Map<String, Object> deleteConversation(AuthUser user, @RequestParam("id") String id) {
        Map<String, Object> conv = ownConversation(user, id);
        db.update("DELETE FROM conversations WHERE id = ?", conv.get("id"));
        return Map.of("ok", true);
    }

    @GetMapping("/document")
    public Map<String, Object> document(AuthUser user, @RequestParam("id") String id) {
        Map<String, Object> doc = ownDocument(user, id);
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("id", doc.get("id"));
        out.put("filename", doc.get("filename"));
        out.put("size_bytes", doc.get("size_bytes"));
        out.put("created_at", doc.get("created_at"));
        out.put("has_file", doc.get("blob_key") != null);
        out.put("notes", doc.get("notes"));
        return Map.of("document", out);
    }

    @DeleteMapping("/document")
    public Map<String, Object> deleteDocument(AuthUser user, @RequestParam("id") String id) {
        Map<String, Object> doc = ownDocument(user, id);
        db.update("DELETE FROM documents WHERE id = ?", doc.get("id")); // the file goes with it (ON DELETE CASCADE)
        return Map.of("ok", true);
    }

    @GetMapping("/file")
    public ResponseEntity<byte[]> file(AuthUser user, @RequestParam("id") String id) {
        Map<String, Object> doc = ownDocument(user, id);
        if (doc.get("blob_key") == null) throw ApiException.error(404, "file_not_stored");
        Map<String, Object> file = db.row("SELECT data FROM document_files WHERE document_id = ?", doc.get("id"));
        if (file == null) throw ApiException.error(404, "file_not_found");

        String name = (String) doc.get("filename");
        String ascii = name.replaceAll("[\"\\\\\\r\\n]", "_").replaceAll("[^\\x20-\\x7E]", "_");
        String mime = doc.get("mime") == null ? "application/octet-stream" : (String) doc.get("mime");
        MediaType type;
        try {
            type = MediaType.parseMediaType(mime);
        } catch (Exception e) {
            type = MediaType.APPLICATION_OCTET_STREAM;
        }
        return ResponseEntity.ok()
                .contentType(type)
                .header(HttpHeaders.CONTENT_DISPOSITION, "attachment; filename=\"" + ascii + "\"; filename*=UTF-8''"
                        + URLEncoder.encode(name, StandardCharsets.UTF_8).replace("+", "%20"))
                .cacheControl(CacheControl.noStore().cachePrivate())
                .body((byte[]) file.get("data"));
    }

    private Map<String, Object> ownConversation(AuthUser user, String id) {
        Map<String, Object> conv = db.row("""
                SELECT id, title, created_at, updated_at FROM conversations WHERE id = ? AND user_id = ?""", parseId(id), user.id());
        if (conv == null) throw ApiException.error(404, "not_found");
        return conv;
    }

    private Map<String, Object> ownDocument(AuthUser user, String id) {
        Map<String, Object> doc = db.row("SELECT * FROM documents WHERE id = ? AND user_id = ?", parseId(id), user.id());
        if (doc == null) throw ApiException.error(404, "not_found");
        return doc;
    }

    static long parseId(String id) {
        if (id == null || !id.matches("\\d{1,18}")) throw ApiException.error(400, "invalid_id");
        return Long.parseLong(id);
    }
}

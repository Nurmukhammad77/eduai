package uz.eduai.ai;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.Base64;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.web.util.HtmlUtils;

import com.anthropic.models.messages.Base64PdfSource;
import com.anthropic.models.messages.ContentBlockParam;
import com.anthropic.models.messages.DocumentBlockParam;
import com.anthropic.models.messages.MessageCreateParams;
import com.anthropic.models.messages.TextBlockParam;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

import jakarta.servlet.http.HttpServletRequest;
import uz.eduai.auth.AuthUser;
import uz.eduai.core.ApiException;
import uz.eduai.core.Db;

/** /api/pdf  POST multipart { file, focus? } -> study notes for a PDF, Word or text file. */
@RestController
public class PdfController {

    private static final Logger log = LoggerFactory.getLogger(PdfController.class);
    private static final long MAX_FILE_BYTES = 4L * 1024 * 1024;
    private static final int MAX_TEXT_CHARS = 150_000;

    static final String SYSTEM = """
            You turn study materials into clear study notes for students in Uzbekistan.

            Write every field in Uzbek (Latin script), even when the document is in another language. Keep technical terms recognisable: you may add the original term in brackets.

            Use only information that is in the document. Do not add facts it does not contain.

            Fields:
            - title: a short title for the material.
            - summary: a short overview in 3-5 sentences.
            - key_points: the 5-8 most important ideas, each one or two sentences, in the order they appear.
            - terms: up to 10 key terms with a one-sentence definition each, taken from the document.
            - conclusion: the main takeaway in 2-3 sentences.

            If the document has almost no readable text, say so in the summary and leave key_points and terms empty.""";

    static final Map<String, Object> NOTES = AiService.object(props(
            "title", AiService.string(),
            "summary", AiService.string(),
            "key_points", AiService.array(AiService.string()),
            "terms", AiService.array(AiService.object(props("term", AiService.string(), "definition", AiService.string()))),
            "conclusion", AiService.string()));

    private final AiService ai;
    private final Db db;
    private final ObjectMapper json;
    private final uz.eduai.core.Settings settings;

    public PdfController(AiService ai, Db db, ObjectMapper json, uz.eduai.core.Settings settings) {
        this.ai = ai;
        this.db = db;
        this.json = json;
        this.settings = settings;
    }

    @PostMapping("/api/pdf")
    public Map<String, Object> notes(AuthUser user, @RequestParam("file") MultipartFile file,
                                     @RequestParam(value = "focus", required = false) String focus,
                                     HttpServletRequest req) throws Exception {
        if (file.isEmpty()) throw ApiException.error(400, "missing_file");
        if (file.getSize() > MAX_FILE_BYTES) throw ApiException.error(413, "file_too_large");
        String kind = kindOf(file);
        if (kind == null) throw ApiException.error(415, "unsupported_type");

        String f = focus == null ? "" : focus.trim();
        f = f.substring(0, Math.min(300, f.length()));
        String task = f.isEmpty() ? "Make study notes for this document."
                : "Make study notes for this document. The student wants to focus on: " + f;

        byte[] bytes = file.getBytes();
        MessageCreateParams.Builder params = ai.request("pdf", SYSTEM, NOTES);
        if (kind.equals("pdf")) {
            DocumentBlockParam doc = DocumentBlockParam.builder()
                    .source(Base64PdfSource.builder().data(Base64.getEncoder().encodeToString(bytes)).build())
                    .build();
            params.addUserMessageOfContentBlockParams(List.of(
                    ContentBlockParam.ofDocument(doc),
                    ContentBlockParam.ofText(TextBlockParam.builder().text(task).build())));
        } else {
            String text;
            try {
                text = kind.equals("docx") ? docxText(bytes) : new String(bytes, StandardCharsets.UTF_8);
            } catch (Exception e) {
                log.warn("[pdf] could not read file: {}", e.getMessage());
                throw ApiException.error(422, "unreadable_file");
            }
            text = text.trim();
            if (text.isEmpty()) throw ApiException.error(422, "empty_file");
            if (text.length() > MAX_TEXT_CHARS) throw ApiException.error(413, "text_too_long");
            params.addUserMessage("<document>\n" + text + "\n</document>\n\n" + task);
        }

        AiService.Outcome<JsonNode> run = ai.run(user, "pdf", req, params.build(), message -> {
            JsonNode notes = ai.jsonAnswer(message);
            return notes != null && notes.isObject() && notes.hasNonNull("title") ? notes : null;
        });

        Long documentId = save(user.id(), file, bytes, run.result());
        pruneFiles(user.id());
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("notes", run.result());
        out.put("usage", run.usage());
        out.put("document_id", documentId);
        return out;
    }

    static String kindOf(MultipartFile file) {
        String name = file.getOriginalFilename() == null ? "" : file.getOriginalFilename().toLowerCase();
        String type = file.getContentType() == null ? "" : file.getContentType();
        if (type.equals("application/pdf") || name.endsWith(".pdf")) return "pdf";
        if (name.endsWith(".docx")) return "docx";
        if (type.startsWith("text/") || name.endsWith(".txt") || name.endsWith(".md")) return "text";
        return null;
    }

    /** Plain text of a .docx file (paragraphs on separate lines), without extra libraries. */
    static String docxText(byte[] bytes) throws Exception {
        try (ZipInputStream zip = new ZipInputStream(new ByteArrayInputStream(bytes))) {
            ZipEntry entry;
            while ((entry = zip.getNextEntry()) != null) {
                if (!entry.getName().equals("word/document.xml")) continue;
                String xml = new String(readLimited(zip, 30L * 1024 * 1024), StandardCharsets.UTF_8);
                String text = xml
                        .replaceAll("</w:p>", "\n")
                        .replaceAll("<w:tab/>", "\t")
                        .replaceAll("<w:br/>", "\n")
                        .replaceAll("<[^>]+>", "");
                return HtmlUtils.htmlUnescape(text).replaceAll("\n{3,}", "\n\n");
            }
        }
        throw new IllegalArgumentException("not a Word document");
    }

    private static byte[] readLimited(InputStream in, long max) throws Exception {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        byte[] buf = new byte[8192];
        long total = 0;
        int n;
        while ((n = in.read(buf)) > 0) {
            total += n;
            if (total > max) throw new IllegalArgumentException("document too large");
            out.write(buf, 0, n);
        }
        return out.toByteArray();
    }

    /** Archives the notes and the original file. Failing to save never hides the notes. */
    private Long save(String userId, MultipartFile file, byte[] bytes, JsonNode notes) {
        try {
            String name = file.getOriginalFilename() == null || file.getOriginalFilename().isBlank() ? "fayl" : file.getOriginalFilename();
            String filename = name.substring(0, Math.min(255, name.length()));
            String notesJson = json.writeValueAsString(notes);
            return db.inTransaction(() -> {
                Long id = db.jdbc.queryForObject("""
                        INSERT INTO documents (user_id, filename, mime, size_bytes, blob_key, notes)
                        VALUES (?, ?, ?, ?, 'db', ?::jsonb) RETURNING id""",
                        Long.class, userId, filename, file.getContentType(), bytes.length, notesJson);
                db.update("INSERT INTO document_files (document_id, data) VALUES (?, ?)", id, bytes);
                return id;
            });
        } catch (Exception e) {
            log.error("[pdf] archive save failed", e);
            return null;
        }
    }

    /**
     * Original uploads live in the database, and the free database is small (1 GB).
     * Keep each user's newest FILE_KEEP_PER_USER files (default 20) and nothing older than
     * FILE_KEEP_DAYS (default 30). The notes stay in the archive; only the original file goes.
     */
    private void pruneFiles(String userId) {
        int perUser = settings.getInt("FILE_KEEP_PER_USER", 20);
        int days = settings.getInt("FILE_KEEP_DAYS", 30);
        try {
            db.update("""
                    DELETE FROM document_files f USING documents d
                    WHERE f.document_id = d.id AND d.user_id = ?
                      AND d.id NOT IN (SELECT id FROM documents WHERE user_id = ? AND blob_key IS NOT NULL
                                       ORDER BY created_at DESC, id DESC LIMIT ?)""", userId, userId, perUser);
            db.update("""
                    DELETE FROM document_files f USING documents d
                    WHERE f.document_id = d.id AND d.created_at < NOW() - make_interval(days => ?)""", days);
            db.update("""
                    UPDATE documents SET blob_key = NULL
                    WHERE blob_key = 'db' AND NOT EXISTS (SELECT 1 FROM document_files f WHERE f.document_id = documents.id)""");
        } catch (Exception e) {
            log.error("[pdf] file cleanup failed", e);
        }
    }

    static Map<String, Object> props(Object... keyValues) {
        Map<String, Object> m = new LinkedHashMap<>();
        for (int i = 0; i < keyValues.length; i += 2) m.put((String) keyValues[i], keyValues[i + 1]);
        return m;
    }
}

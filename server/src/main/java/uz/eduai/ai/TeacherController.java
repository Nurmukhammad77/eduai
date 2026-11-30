package uz.eduai.ai;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import com.anthropic.models.messages.MessageCreateParams;

import jakarta.servlet.http.HttpServletRequest;
import uz.eduai.auth.AuthUser;
import uz.eduai.core.ApiException;
import uz.eduai.core.Db;

/**
 * /api/teacher
 *   GET  -> the user's plan and remaining uses
 *   POST -> { messages: [{ role, content }], conversation_id? } -> AI Teacher reply
 */
@RestController
@RequestMapping("/api/teacher")
public class TeacherController {

    private static final Logger log = LoggerFactory.getLogger(TeacherController.class);
    private static final int MAX_MESSAGES = 12, MAX_MESSAGE_CHARS = 4000, MAX_TOTAL_CHARS = 24000;

    static final String SYSTEM = """
            You are the AI Teacher inside EDUAI, a study platform for school and university students in Uzbekistan.

            Reply in Uzbek (Latin script). If the student writes in another language, reply in that language.

            How to teach:
            - Explain in simple, everyday words. If you must use a term, define it in a few words.
            - Give one or two short, concrete examples. For maths and science, show the steps.
            - Keep replies easy to read on a phone: usually under 250 words. Go longer only when the student asks for more detail.
            - When the student gives an answer or their own solution, check it: say clearly whether it is right, point to the exact mistake if it is not, and show the correct reasoning.
            - When it helps learning, finish with one short practice question.

            Formatting: plain text in short paragraphs. You may use **bold** for key terms and lines starting with "- " or "1. " for lists. Do not use headings, tables, LaTeX or code blocks unless the student asks for code. Write formulas inline, for example a^2 + b^2 = c^2.

            If a question has nothing to do with studying, answer briefly and kindly, then steer back to learning.""";

    private record Msg(String role, String content) {}

    private final AiService ai;
    private final UsageService usage;
    private final Db db;

    public TeacherController(AiService ai, UsageService usage, Db db) {
        this.ai = ai;
        this.usage = usage;
        this.db = db;
    }

    @GetMapping
    public Map<String, Object> usage(AuthUser user) {
        return usage.read(user.id());
    }

    @PostMapping
    public Map<String, Object> ask(AuthUser user, @RequestBody Map<String, Object> body, HttpServletRequest req) {
        List<Msg> messages = parse(body.get("messages"));
        if (messages == null) throw ApiException.error(400, "invalid_messages");

        MessageCreateParams.Builder params = ai.request("teacher", SYSTEM, null);
        for (Msg m : messages) {
            if (m.role().equals("user")) params.addUserMessage(m.content());
            else params.addAssistantMessage(m.content());
        }
        AiService.Outcome<String> run = ai.run(user, "teacher", req, params.build(), message -> {
            String reply = AiService.text(message);
            return reply.isEmpty() ? null : reply;
        });

        String question = messages.get(messages.size() - 1).content();
        Long conversationId = save(user.id(), body.get("conversation_id"), messages.get(0).content(), question, run.result());
        Map<String, Object> out = new java.util.LinkedHashMap<>();
        out.put("reply", run.result());
        out.put("usage", run.usage());
        out.put("conversation_id", conversationId);
        return out;
    }

    private static List<Msg> parse(Object raw) {
        if (!(raw instanceof List<?> list)) return null;
        List<?> recent = list.subList(Math.max(0, list.size() - MAX_MESSAGES), list.size());
        List<Msg> out = new ArrayList<>();
        int total = 0;
        for (Object item : recent) {
            if (!(item instanceof Map<?, ?> m)) return null;
            Object role = m.get("role"), content = m.get("content");
            if (!("user".equals(role) || "assistant".equals(role)) || !(content instanceof String text)) return null;
            text = text.trim();
            if (text.isEmpty() || text.length() > MAX_MESSAGE_CHARS) return null;
            total += text.length();
            out.add(new Msg((String) role, text));
        }
        while (!out.isEmpty() && !out.get(0).role().equals("user")) out.remove(0);
        if (out.isEmpty() || total > MAX_TOTAL_CHARS || !out.get(out.size() - 1).role().equals("user")) return null;
        return out;
    }

    /** Archives the question and the answer. Failing to save never hides the answer. */
    private Long save(String userId, Object requestedId, String firstQuestion, String question, String reply) {
        try {
            return db.inTransaction(() -> {
                Long id = null;
                long wanted = requestedId instanceof Number n ? n.longValue()
                        : requestedId instanceof String s && s.matches("\\d{1,18}") ? Long.parseLong(s) : 0;
                if (wanted > 0) {
                    Map<String, Object> own = db.row("SELECT id FROM conversations WHERE id = ? AND user_id = ?", wanted, userId);
                    if (own != null) id = Db.toLong(own.get("id"));
                }
                if (id == null) {
                    String title = firstQuestion.replaceAll("\\s+", " ").trim();
                    title = title.isEmpty() ? "Suhbat" : title.substring(0, Math.min(80, title.length()));
                    id = db.jdbc.queryForObject("INSERT INTO conversations (user_id, title) VALUES (?, ?) RETURNING id",
                            Long.class, userId, title);
                }
                db.update("INSERT INTO conversation_messages (conversation_id, role, content) VALUES (?, 'user', ?), (?, 'assistant', ?)",
                        id, question, id, reply);
                db.update("UPDATE conversations SET updated_at = NOW() WHERE id = ?", id);
                return id;
            });
        } catch (Exception e) {
            log.error("[teacher] archive save failed", e);
            return null;
        }
    }
}

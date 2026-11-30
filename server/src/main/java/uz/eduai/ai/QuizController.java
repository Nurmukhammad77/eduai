package uz.eduai.ai;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

import com.fasterxml.jackson.databind.JsonNode;

import jakarta.servlet.http.HttpServletRequest;
import uz.eduai.auth.AuthUser;
import uz.eduai.core.ApiException;
import uz.eduai.core.Db;

/**
 * /api/quiz         POST { topic? | material?, count } -> multiple-choice test with explanations
 * /api/quiz/result  POST { topic, score, total }       -> saves a finished test (no AI use)
 */
@RestController
public class QuizController {

    static final String SYSTEM = """
            You write multiple-choice tests for students in Uzbekistan. Write everything in Uzbek (Latin script).

            Rules for each question:
            - Exactly 4 options, with exactly one correct answer. answer_index is the 0-based index of the correct option.
            - Wrong options must be plausible mistakes a student could really make, not obviously silly.
            - Vary the position of the correct answer across questions.
            - explanation: 1-3 sentences saying why the correct answer is right and what the common mistake is.

            Cover different parts of the material rather than asking the same thing twice. Mix easy recall questions with a few that need understanding.
            When study material is given, base every question on it. When only a topic is given, use well-established school or university knowledge.
            title: a short name for the test (the topic).""";

    static final Map<String, Object> QUIZ = AiService.object(PdfController.props(
            "title", AiService.string(),
            "questions", AiService.array(AiService.object(PdfController.props(
                    "question", AiService.string(),
                    "options", AiService.array(AiService.string()),
                    "answer_index", AiService.integer(),
                    "explanation", AiService.string())))));

    private final AiService ai;
    private final Db db;

    public QuizController(AiService ai, Db db) {
        this.ai = ai;
        this.db = db;
    }

    @PostMapping("/api/quiz")
    public Map<String, Object> create(AuthUser user, @RequestBody Map<String, Object> body, HttpServletRequest req) {
        String source = AiService.source(body);
        Integer requested = intOrNull(body.get("count"));
        int count = requested != null && requested == 10 ? 10 : 5;

        var params = ai.request("quiz", SYSTEM, QUIZ).addUserMessage(source + "\n\nWrite a test with " + count + " questions.");
        AiService.Outcome<Map<String, Object>> run = ai.run(user, "quiz", req, params.build(), message -> {
            JsonNode quiz = ai.jsonAnswer(message);
            if (quiz == null) return null;
            List<JsonNode> questions = new ArrayList<>();
            for (JsonNode q : quiz.path("questions")) {
                int answer = q.path("answer_index").asInt(-1);
                if (q.path("options").size() == 4 && answer >= 0 && answer < 4) questions.add(q);
            }
            if (questions.isEmpty()) return null;
            Map<String, Object> out = new LinkedHashMap<>();
            out.put("title", quiz.path("title").asText(""));
            out.put("questions", questions);
            return out;
        });
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("quiz", run.result());
        out.put("usage", run.usage());
        return out;
    }

    @PostMapping("/api/quiz/result")
    public org.springframework.http.ResponseEntity<Map<String, Object>> result(AuthUser user, @RequestBody Map<String, Object> body) {
        String topic = body.get("topic") instanceof String s ? s.trim() : "";
        topic = topic.substring(0, Math.min(200, topic.length()));
        Integer score = intOrNull(body.get("score"));
        Integer total = intOrNull(body.get("total"));
        if (topic.isEmpty() || score == null || total == null || total < 1 || total > 50 || score < 0 || score > total) {
            throw ApiException.error(400, "invalid_result");
        }
        db.update("INSERT INTO quiz_results (user_id, topic, score, total) VALUES (?, ?, ?, ?)", user.id(), topic, score, total);
        return org.springframework.http.ResponseEntity.status(201).body(Map.of("ok", true));
    }

    static Integer intOrNull(Object value) {
        if (value instanceof Number n && n.doubleValue() == Math.rint(n.doubleValue())) return n.intValue();
        if (value instanceof String s && s.matches("-?\\d{1,9}")) return Integer.parseInt(s);
        return null;
    }
}

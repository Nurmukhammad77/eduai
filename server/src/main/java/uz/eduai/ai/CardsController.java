package uz.eduai.ai;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import com.fasterxml.jackson.databind.JsonNode;

import jakarta.servlet.http.HttpServletRequest;
import uz.eduai.auth.AuthUser;
import uz.eduai.core.ApiException;
import uz.eduai.core.Db;

/**
 * Smart Flashcards
 *   GET  /api/cards              -> the user's decks with due/learned counts
 *   GET  /api/cards/deck?id=N    -> cards due now in one deck (?all=1 for every card)
 *   POST /api/cards              -> { topic? | material?, count } -> AI creates a new deck
 *   POST /api/cards/review       -> { card_id, grade: again|hard|good|easy } -> reschedules the card
 */
@RestController
@RequestMapping("/api/cards")
public class CardsController {

    static final String SYSTEM = """
            You make flashcards for students in Uzbekistan. Write everything in Uzbek (Latin script); for language-learning material, keep the foreign words in their own language.

            Each card tests one fact or idea:
            - front: a short question, term or prompt (under 120 characters).
            - back: the answer in 1-2 short sentences (under 250 characters).
            Cover the most important points first and do not repeat the same fact on two cards.
            When study material is given, use only facts from it. When only a topic is given, use well-established knowledge.
            title: a short name for the deck.""";

    static final Map<String, Object> DECK = AiService.object(PdfController.props(
            "title", AiService.string(),
            "cards", AiService.array(AiService.object(PdfController.props("front", AiService.string(), "back", AiService.string())))));

    /** Next review time for a card (simple SM-2 style spaced repetition). */
    record Schedule(int interval, double ease, Instant dueAt) {}

    static Schedule schedule(int interval, double ease, String grade, Instant now) {
        Duration wait;
        switch (grade) {
            case "again" -> {
                interval = 0;
                ease = Math.max(1.3, ease - 0.2);
                wait = Duration.ofMinutes(10);
            }
            case "hard" -> {
                interval = Math.max(1, (int) Math.round(interval * 1.2));
                ease = Math.max(1.3, ease - 0.15);
                wait = Duration.ofDays(interval);
            }
            case "good" -> {
                interval = interval == 0 ? 1 : interval == 1 ? 3 : (int) Math.round(interval * ease);
                wait = Duration.ofDays(interval);
            }
            default -> { // easy
                interval = interval == 0 ? 3 : (int) Math.round(interval * ease * 1.3);
                ease = Math.min(3, ease + 0.15);
                wait = Duration.ofDays(interval);
            }
        }
        return new Schedule(interval, ease, now.plus(wait));
    }

    private final AiService ai;
    private final Db db;

    public CardsController(AiService ai, Db db) {
        this.ai = ai;
        this.db = db;
    }

    @GetMapping
    public Map<String, Object> decks(AuthUser user) {
        return Map.of("decks", db.rows("""
                SELECT d.id, d.title, d.created_at,
                       count(c.id)::int AS total,
                       (count(c.id) FILTER (WHERE c.due_at <= NOW()))::int AS due,
                       (count(c.id) FILTER (WHERE c.interval_days >= 7))::int AS learned
                FROM decks d LEFT JOIN cards c ON c.deck_id = d.id
                WHERE d.user_id = ?
                GROUP BY d.id ORDER BY d.created_at DESC""", user.id()));
    }

    @GetMapping("/deck")
    public Map<String, Object> deck(AuthUser user, @RequestParam("id") String rawId,
                                    @RequestParam(value = "all", required = false) String all) {
        if (!rawId.matches("\\d{1,18}")) throw ApiException.error(400, "invalid_deck");
        long id = Long.parseLong(rawId);
        Map<String, Object> deck = db.row("SELECT id, title FROM decks WHERE id = ? AND user_id = ?", id, user.id());
        if (deck == null) throw ApiException.error(404, "not_found");
        List<Map<String, Object>> cards = "1".equals(all)
                ? db.rows("SELECT id, front, back, interval_days, due_at FROM cards WHERE deck_id = ? ORDER BY id", id)
                : db.rows("""
                        SELECT id, front, back, interval_days, due_at FROM cards
                        WHERE deck_id = ? AND due_at <= NOW() ORDER BY due_at LIMIT 50""", id);
        return Map.of("deck", deck, "cards", cards);
    }

    @PostMapping("/review")
    public Map<String, Object> review(AuthUser user, @RequestBody Map<String, Object> body) {
        Integer cardId = QuizController.intOrNull(body.get("card_id"));
        Object grade = body.get("grade");
        if (cardId == null || !List.of("again", "hard", "good", "easy").contains(grade)) throw ApiException.error(400, "invalid_review");
        Map<String, Object> card = db.row("SELECT id, interval_days, ease FROM cards WHERE id = ? AND user_id = ?", (long) cardId, user.id());
        if (card == null) throw ApiException.error(404, "not_found");

        Schedule next = schedule(Db.toInt(card.get("interval_days")), ((Number) card.get("ease")).doubleValue(), (String) grade, Instant.now());
        db.update("""
                UPDATE cards SET interval_days = ?, ease = ?, due_at = ?, reps = reps + 1, last_reviewed_at = NOW()
                WHERE id = ?""", next.interval(), (float) next.ease(), Db.ts(next.dueAt()), (long) cardId);
        db.update("INSERT INTO card_reviews (card_id, user_id, grade) VALUES (?, ?, ?)", (long) cardId, user.id(), grade);
        return Map.of("interval_days", next.interval(), "due_at", next.dueAt());
    }

    @PostMapping
    public ResponseEntity<Map<String, Object>> create(AuthUser user, @RequestBody Map<String, Object> body, HttpServletRequest req) {
        String source = AiService.source(body);
        Integer requested = QuizController.intOrNull(body.get("count"));
        int count = requested != null && List.of(10, 15, 20).contains(requested) ? requested : 10;

        var params = ai.request("cards", SYSTEM, DECK).addUserMessage(source + "\n\nMake " + count + " flashcards.");
        record NewDeck(String title, List<String[]> cards) {}
        AiService.Outcome<NewDeck> run = ai.run(user, "cards", req, params.build(), message -> {
            JsonNode deck = ai.jsonAnswer(message);
            if (deck == null) return null;
            List<String[]> cards = new ArrayList<>();
            for (JsonNode c : deck.path("cards")) {
                String front = c.path("front").asText("").trim(), back = c.path("back").asText("").trim();
                if (!front.isEmpty() && !back.isEmpty()) cards.add(new String[] {front, back});
            }
            if (cards.isEmpty()) return null;
            String title = deck.path("title").asText("").trim();
            title = title.isEmpty() ? "Kartochkalar" : title.substring(0, Math.min(200, title.length()));
            return new NewDeck(title, cards);
        });

        Map<String, Object> saved = db.inTransaction(() -> {
            Map<String, Object> deck = db.row("INSERT INTO decks (user_id, title) VALUES (?, ?) RETURNING id, title",
                    user.id(), run.result().title());
            for (String[] c : run.result().cards()) {
                db.update("INSERT INTO cards (deck_id, user_id, front, back) VALUES (?, ?, ?, ?)",
                        deck.get("id"), user.id(), c[0], c[1]);
            }
            Map<String, Object> out = new LinkedHashMap<>(deck);
            out.put("total", run.result().cards().size());
            return out;
        });
        return ResponseEntity.status(201).body(Map.of("deck", saved, "usage", run.usage()));
    }
}

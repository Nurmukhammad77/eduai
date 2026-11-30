package uz.eduai;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

import uz.eduai.TestSupport.Browser;
import uz.eduai.TestSupport.MockApi;
import uz.eduai.payments.PaymentService;

/** The AI tools, archive, profile and progress — as a student uses them (Pro, so limits don't interfere). */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class ToolsTest {

    @DynamicPropertySource
    static void props(DynamicPropertyRegistry r) {
        TestSupport.configure(r, "tools_test", Map.of("FILE_KEEP_PER_USER", "2", "FILE_KEEP_DAYS", "30", "AI_MODEL_QUIZ", "claude-haiku-5-5"));
    }

    @LocalServerPort int port;
    @Autowired JdbcTemplate jdbc;
    @Autowired PaymentService payments;

    private Browser proUser(String email) {
        Browser b = new Browser(port);
        b.ip = "10.3." + Math.abs(email.hashCode() % 200) + ".1";
        String id = b.signUp(email);
        jdbc.update("INSERT INTO user_plans (user_id, plan, pro_until) VALUES (?, 'pro', NOW() + interval '30 days')", id);
        return b;
    }

    @Test
    void teacherArchiveAndOwnership() {
        Browser a = proUser("arch-a@example.com"), b = proUser("arch-b@example.com");

        var r = a.ask("Fotosintez nima?");
        assertEquals(200, r.status(), r.text());
        long conv = r.json().path("conversation_id").asLong();
        assertTrue(conv > 0);
        r = a.post("/api/teacher", Map.of("conversation_id", conv, "messages", List.of(
                Map.of("role", "user", "content", "Fotosintez nima?"),
                Map.of("role", "assistant", "content", "Sodda javob."),
                Map.of("role", "user", "content", "Misol bering"))));
        assertEquals(conv, r.json().path("conversation_id").asLong(), "follow-up stays in the same conversation");
        r = b.post("/api/teacher", Map.of("conversation_id", conv, "messages", List.of(Map.of("role", "user", "content", "Salom"))));
        assertTrue(r.json().path("conversation_id").asLong() != conv, "cannot write into someone else's conversation");
        assertEquals(400, a.post("/api/teacher", Map.of("messages", List.of(Map.of("role", "assistant", "content", "x")))).status());

        var list = a.get("/api/archive").json();
        assertEquals(1, list.path("conversations").size());
        assertEquals(2, list.path("conversations").get(0).path("questions").asInt());
        assertEquals("Fotosintez nima?", list.path("conversations").get(0).path("title").asText());
        assertTrue(list.path("conversations").get(0).path("id").isNumber(), "ids are numbers, not strings");

        var one = a.get("/api/archive/conversation?id=" + conv).json();
        assertEquals(4, one.path("messages").size());
        assertEquals("Sodda javob.", one.path("messages").get(3).path("content").asText());
        assertEquals(404, b.get("/api/archive/conversation?id=" + conv).status());
        assertEquals(400, a.get("/api/archive/conversation?id=abc").status());
        assertEquals(404, b.delete("/api/archive/conversation?id=" + conv).status());
        assertEquals(200, a.delete("/api/archive/conversation?id=" + conv).status());
        assertEquals(0, jdbc.queryForObject("SELECT count(*) FROM conversation_messages WHERE conversation_id = ?", Integer.class, conv));
    }

    @Test
    void smartPdfKeepsTheFileAndReadsWord() throws Exception {
        Browser a = proUser("pdf-a@example.com"), b = proUser("pdf-b@example.com");
        byte[] txt = "Fotosintez — o‘simliklar oziq tayyorlaydi.".getBytes(StandardCharsets.UTF_8);
        var r = a.postFile("/api/pdf", "dars.txt", "text/plain", txt);
        assertEquals(200, r.status(), r.text());
        assertEquals("Fotosintez", r.json().path("notes").path("title").asText());
        long doc = r.json().path("document_id").asLong();

        var list = a.get("/api/archive").json().path("documents");
        assertEquals("dars.txt", list.get(0).path("filename").asText());
        assertTrue(list.get(0).path("has_file").asBoolean());
        assertEquals(2, a.get("/api/archive/document?id=" + doc).json().path("document").path("notes").path("key_points").size());

        var file = a.get("/api/archive/file?id=" + doc);
        assertEquals(200, file.status());
        assertArrayEquals(txt, file.text().getBytes(StandardCharsets.UTF_8), "the original file can be downloaded again");
        assertTrue(file.header("content-disposition").contains("dars.txt"));
        assertEquals(404, b.get("/api/archive/file?id=" + doc).status());
        assertEquals(404, b.get("/api/archive/document?id=" + doc).status());

        // Word file: the text inside is sent to Claude
        int before = MockApi.callsTo("/v1/messages").size();
        r = a.postFile("/api/pdf", "konspekt.docx", "application/vnd.openxmlformats-officedocument.wordprocessingml.document",
                docx("Birinchi paragraf &amp; belgi", "Ikkinchi paragraf"));
        assertEquals(200, r.status(), r.text());
        String sent = MockApi.callsTo("/v1/messages").get(before).json().path("messages").get(0).path("content").toString();
        assertTrue(sent.contains("Birinchi paragraf & belgi") && sent.contains("Ikkinchi paragraf"), sent);

        // PDF: sent as a document block
        before = MockApi.callsTo("/v1/messages").size();
        r = a.postFile("/api/pdf", "kitob.pdf", "application/pdf", "%PDF-1.4 fake".getBytes(StandardCharsets.US_ASCII));
        assertEquals(200, r.status(), r.text());
        var block = MockApi.callsTo("/v1/messages").get(before).json().path("messages").get(0).path("content").get(0);
        assertEquals("document", block.path("type").asText());
        assertEquals("application/pdf", block.path("source").path("media_type").asText());

        assertEquals(415, a.postFile("/api/pdf", "rasm.png", "image/png", new byte[] {1, 2, 3}).status());
        assertEquals(422, a.postFile("/api/pdf", "bo'sh.txt", "text/plain", "   ".getBytes()).status());

        assertEquals(200, a.delete("/api/archive/document?id=" + doc).status());
        assertEquals(0, jdbc.queryForObject("SELECT count(*) FROM document_files WHERE document_id = ?", Integer.class, doc));
    }

    @Test
    void oldUploadsAreRemovedButNotesStay() {
        Browser a = proUser("files@example.com");
        long[] docs = new long[3];
        for (int i = 0; i < 3; i++) {
            var r = a.postFile("/api/pdf", "dars" + i + ".txt", "text/plain", ("Matn " + i).getBytes(StandardCharsets.UTF_8));
            assertEquals(200, r.status(), r.text());
            docs[i] = r.json().path("document_id").asLong();
        }
        // keep only the newest 2 files per user (FILE_KEEP_PER_USER=2 in this test)
        assertEquals(404, a.get("/api/archive/file?id=" + docs[0]).status(), "oldest original file removed");
        assertTrue(!a.get("/api/archive/document?id=" + docs[0]).json().path("document").path("has_file").asBoolean());
        assertEquals("Fotosintez", a.get("/api/archive/document?id=" + docs[0]).json().path("document").path("notes").path("title").asText(),
                "the notes stay in the archive");
        assertEquals(200, a.get("/api/archive/file?id=" + docs[2]).status());

        // files older than 30 days are removed at the next upload (anyone's)
        jdbc.update("UPDATE documents SET created_at = NOW() - interval '31 days' WHERE id = ?", docs[2]);
        proUser("files2@example.com").postFile("/api/pdf", "x.txt", "text/plain", "Matn".getBytes(StandardCharsets.UTF_8));
        assertEquals(404, a.get("/api/archive/file?id=" + docs[2]).status(), "31-day-old file removed");
        assertEquals(200, a.get("/api/archive/file?id=" + docs[1]).status(), "recent file kept");
    }

    @Test
    void quizCardsAndProgress() {
        Browser a = proUser("study@example.com");
        var r = a.post("/api/quiz", Map.of("topic", "Kasrlar", "count", "10"));
        assertEquals(200, r.status(), r.text());
        var quizCall = MockApi.callsTo("/v1/messages").get(MockApi.callsTo("/v1/messages").size() - 1);
        assertEquals("claude-haiku-5-5", quizCall.json().path("model").asText(), "AI_MODEL_QUIZ picks the quiz model");
        assertTrue(!quizCall.json().has("fallbacks") && quizCall.headers().get("anthropic-beta") == null,
                "Haiku gets no refusal-fallback parameter (it would reject it)");
        assertEquals(1, r.json().path("quiz").path("questions").size(), "questions without 4 options are dropped");
        assertEquals(400, a.post("/api/quiz", Map.of("topic", "")).status());
        assertEquals(400, a.post("/api/quiz", Map.of("material", "x".repeat(30_001))).status());

        assertEquals(201, a.post("/api/quiz/result", Map.of("topic", "Kasrlar", "score", 4, "total", 5)).status());
        assertEquals(201, a.post("/api/quiz/result", Map.of("topic", "Tarix", "score", 1, "total", 5)).status());
        assertEquals(400, a.post("/api/quiz/result", Map.of("topic", "X", "score", 6, "total", 5)).status());

        r = a.post("/api/cards", Map.of("topic", "Inglizcha so'zlar", "count", 15));
        assertEquals(201, r.status(), r.text());
        var cardsCall = MockApi.callsTo("/v1/messages").get(MockApi.callsTo("/v1/messages").size() - 1);
        assertEquals("claude-opus-5-5", cardsCall.json().path("model").asText(), "other tools keep AI_MODEL");
        assertEquals("default", cardsCall.json().path("fallbacks").asText());
        assertEquals(2, r.json().path("deck").path("total").asInt(), "empty cards are dropped");
        long deck = r.json().path("deck").path("id").asLong();
        var decks = a.get("/api/cards").json().path("decks");
        assertEquals(2, decks.get(0).path("due").asInt());
        var cards = a.get("/api/cards/deck?id=" + deck).json().path("cards");
        assertEquals(2, cards.size());
        long card = cards.get(0).path("id").asLong();

        r = a.post("/api/cards/review", Map.of("card_id", card, "grade", "good"));
        assertEquals(1, r.json().path("interval_days").asInt());
        r = a.post("/api/cards/review", Map.of("card_id", card, "grade", "good"));
        assertEquals(3, r.json().path("interval_days").asInt());
        r = a.post("/api/cards/review", Map.of("card_id", card, "grade", "easy"));
        assertEquals(Math.round(3 * 2.5 * 1.3), r.json().path("interval_days").asInt());
        assertEquals(400, a.post("/api/cards/review", Map.of("card_id", card, "grade", "perfect")).status());
        assertEquals(1, a.get("/api/cards/deck?id=" + deck).json().path("cards").size(), "reviewed card is not due now");
        assertEquals(2, a.get("/api/cards/deck?id=" + deck + "&all=1").json().path("cards").size());
        assertEquals(404, proUser("other@example.com").get("/api/cards/deck?id=" + deck).status());

        var p = a.get("/api/progress").json();
        assertEquals(2, p.path("quizzes").path("tests").asInt());
        assertEquals(50, p.path("quizzes").path("avg_percent").asInt());
        assertEquals("Kasrlar", p.path("topics").path("strong").get(0).path("topic").asText());
        assertEquals("Tarix", p.path("topics").path("weak").get(0).path("topic").asText());
        assertEquals(1, p.path("ai_by_feature").path("quiz").asInt());
        assertEquals(1, p.path("ai_by_feature").path("cards").asInt());
        assertEquals(3, p.path("cards").path("reviews").asInt());
        assertEquals(1, p.path("activity").path("streak").asInt());
        assertEquals(14, p.path("activity").path("last14").size());
        assertTrue(p.path("activity").path("last14").get(13).path("actions").asInt() >= 7);
    }

    @Test
    void profileShowsSubscriptionAndPayments() {
        Browser a = new Browser(port);
        a.ip = "10.4.0.1";
        String id = a.signUp("payer@example.com");
        var p = a.get("/api/profile").json();
        assertEquals("free", p.path("subscription").path("plan").asText());
        assertTrue(p.path("login_methods").toString().contains("password"));

        Long pay = jdbc.queryForObject("INSERT INTO payments (user_id, provider, amount, days, status) VALUES (?, 'click', 49000, 30, 'pending') RETURNING id", Long.class, id);
        payments.markPaid(pay);
        p = a.get("/api/profile").json();
        assertEquals("pro", p.path("subscription").path("plan").asText());
        assertEquals("click", p.path("subscription").path("last_payment").path("provider").asText());
        assertEquals(49000, p.path("subscription").path("last_payment").path("amount").asLong());
        assertEquals("paid", p.path("payments").get(0).path("status").asText());
        assertTrue(p.path("subscription").path("pro_until").asText().endsWith("Z"), "dates are ISO strings");
        assertEquals(30, p.path("usage").path("daily_limit").asInt());

        var checkout = a.get("/api/checkout").json();
        assertEquals(49000, checkout.path("price").asLong());
        assertTrue(!checkout.path("providers").path("payme").asBoolean(), "no merchant keys yet");
        assertEquals(503, a.post("/api/checkout", Map.of("provider", "payme")).status());
        assertEquals(400, a.post("/api/checkout", Map.of("provider", "paypal")).status());
    }

    private static byte[] docx(String... paragraphs) throws Exception {
        StringBuilder xml = new StringBuilder("<?xml version=\"1.0\"?><w:document xmlns:w=\"x\"><w:body>");
        for (String p : paragraphs) xml.append("<w:p><w:r><w:t>").append(p).append("</w:t></w:r></w:p>");
        xml.append("</w:body></w:document>");
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        try (ZipOutputStream zip = new ZipOutputStream(out)) {
            zip.putNextEntry(new ZipEntry("word/document.xml"));
            zip.write(xml.toString().getBytes(StandardCharsets.UTF_8));
            zip.closeEntry();
        }
        return out.toByteArray();
    }
}

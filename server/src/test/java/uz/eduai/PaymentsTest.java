package uz.eduai;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Duration;
import java.time.Instant;
import java.util.Base64;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.Map;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

import com.fasterxml.jackson.databind.JsonNode;

import uz.eduai.TestSupport.Browser;
import uz.eduai.TestSupport.MockApi;
import uz.eduai.ai.UsageService;

/** Payme (JSON-RPC), Click (signed form) and Uzum (status re-check) — against simulated providers. */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class PaymentsTest {

    @DynamicPropertySource
    static void props(DynamicPropertyRegistry r) {
        TestSupport.configure(r, "payments_test", Map.of(
                "PAYME_MERCHANT_ID", "test-merchant",
                "PAYME_KEY", "test-key",
                "CLICK_SERVICE_ID", "111",
                "CLICK_MERCHANT_ID", "222",
                "CLICK_SECRET_KEY", "click-secret",
                "UZUM_API_URL", MockApi.url(),
                "UZUM_TERMINAL_ID", "11111111-1111-1111-1111-111111111111",
                "UZUM_API_KEY", "22222222-2222-2222-2222-222222222222"));
    }

    @LocalServerPort int port;
    @Autowired JdbcTemplate jdbc;
    @Autowired UsageService usage;

    static final String AUTH = "Basic " + Base64.getEncoder().encodeToString("Paycom:test-key".getBytes());
    static final long AMOUNT = 49000L * 100;
    String userId;
    Browser server;

    @BeforeEach
    void setUp() {
        jdbc.update("DELETE FROM payments");
        jdbc.update("DELETE FROM user_plans");
        jdbc.update("DELETE FROM \"user\"");
        jdbc.update("INSERT INTO \"user\" (id, name, email, \"emailVerified\", \"createdAt\", \"updatedAt\") VALUES ('u1', 'T', 't@example.com', true, NOW(), NOW())");
        userId = "u1";
        server = new Browser(port);
        server.origin = null; // providers' servers send no Origin
    }

    long newPayment(String provider) {
        return jdbc.queryForObject("INSERT INTO payments (user_id, provider, amount, days) VALUES (?, ?, 49000, 30) RETURNING id", Long.class, userId, provider);
    }

    JsonNode rpc(String method, Map<String, Object> params, String auth) {
        var b = server.builder("/api/payme").header("Content-Type", "application/json");
        if (auth != null) b.header("Authorization", auth);
        try {
            return server.send(b.POST(java.net.http.HttpRequest.BodyPublishers.ofString(
                    TestSupport.JSON.writeValueAsString(Map.of("id", 7, "method", method, "params", params))))).json();
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }

    JsonNode rpc(String method, Map<String, Object> params) {
        return rpc(method, params, AUTH);
    }

    double proDaysLeft() {
        Object until = usage.read(userId).get("pro_until");
        return until == null ? 0 : Duration.between(Instant.now(), (Instant) until).toMinutes() / 1440.0;
    }

    String plan() {
        return (String) usage.read(userId).get("plan");
    }

    @Test
    void payme() {
        long p1 = newPayment("payme");
        Map<String, Object> account = Map.of("order_id", String.valueOf(p1));

        assertEquals(-32504, rpc("CheckPerformTransaction", Map.of("amount", AMOUNT, "account", account),
                "Basic " + Base64.getEncoder().encodeToString("Paycom:wrong".getBytes())).path("error").path("code").asInt());
        assertEquals(-32504, rpc("CheckPerformTransaction", Map.of("amount", AMOUNT, "account", account), null).path("error").path("code").asInt());
        assertEquals(-31001, rpc("CheckPerformTransaction", Map.of("amount", AMOUNT + 100, "account", account)).path("error").path("code").asInt());
        assertEquals(-31050, rpc("CheckPerformTransaction", Map.of("amount", AMOUNT, "account", Map.of("order_id", "999999"))).path("error").path("code").asInt());
        var ok = rpc("CheckPerformTransaction", Map.of("amount", AMOUNT, "account", account));
        assertTrue(ok.path("result").path("allow").asBoolean());
        assertEquals(7, ok.path("id").asInt());
        assertEquals("2.0", ok.path("jsonrpc").asText());

        var r = rpc("CreateTransaction", Map.of("id", "pm-1", "time", System.currentTimeMillis(), "amount", AMOUNT, "account", account));
        assertEquals(1, r.path("result").path("state").asInt());
        assertEquals(String.valueOf(p1), r.path("result").path("transaction").asText());
        long createTime = r.path("result").path("create_time").asLong();
        r = rpc("CreateTransaction", Map.of("id", "pm-1", "time", System.currentTimeMillis(), "amount", AMOUNT, "account", account));
        assertEquals(createTime, r.path("result").path("create_time").asLong(), "repeated create is idempotent");
        assertEquals(-31051, rpc("CreateTransaction", Map.of("id", "pm-OTHER", "time", 1, "amount", AMOUNT, "account", account)).path("error").path("code").asInt());

        assertEquals("free", plan());
        r = rpc("PerformTransaction", Map.of("id", "pm-1"));
        assertEquals(2, r.path("result").path("state").asInt());
        long performTime = r.path("result").path("perform_time").asLong();
        assertEquals("pro", plan());
        assertTrue(proDaysLeft() > 29.9 && proDaysLeft() < 30.1, "30 days of Pro");
        assertEquals(performTime, rpc("PerformTransaction", Map.of("id", "pm-1")).path("result").path("perform_time").asLong());
        assertTrue(proDaysLeft() < 30.1, "repeated perform does not add days twice");

        r = rpc("CheckTransaction", Map.of("id", "pm-1"));
        assertEquals(2, r.path("result").path("state").asInt());
        assertEquals(performTime, r.path("result").path("perform_time").asLong());
        assertTrue(r.path("result").path("reason").isNull());

        r = rpc("GetStatement", Map.of("from", 0, "to", System.currentTimeMillis() + 1000));
        assertEquals(1, r.path("result").path("transactions").size());
        assertEquals("pm-1", r.path("result").path("transactions").get(0).path("id").asText());
        assertEquals(AMOUNT, r.path("result").path("transactions").get(0).path("amount").asLong());

        assertEquals(-31003, rpc("PerformTransaction", Map.of("id", "missing")).path("error").path("code").asInt());
        assertEquals(-2, rpc("CancelTransaction", Map.of("id", "pm-1", "reason", 5)).path("result").path("state").asInt());
        assertEquals("free", plan(), "refund takes Pro back");
        assertEquals(-2, rpc("CancelTransaction", Map.of("id", "pm-1", "reason", 5)).path("result").path("state").asInt());

        long p2 = newPayment("payme");
        rpc("CreateTransaction", Map.of("id", "pm-2", "time", 1, "amount", AMOUNT, "account", Map.of("order_id", String.valueOf(p2))));
        assertEquals(-1, rpc("CancelTransaction", Map.of("id", "pm-2", "reason", 3)).path("result").path("state").asInt());
        assertEquals(-31008, rpc("PerformTransaction", Map.of("id", "pm-2")).path("error").path("code").asInt());
        assertEquals(-32601, rpc("NoSuchMethod", Map.of()).path("error").path("code").asInt());

        // A transaction older than 12 hours is cancelled, and the cancel is kept.
        long p3 = newPayment("payme");
        rpc("CreateTransaction", Map.of("id", "pm-3", "time", 1, "amount", AMOUNT, "account", Map.of("order_id", String.valueOf(p3))));
        jdbc.update("UPDATE payments SET provider_create_time = provider_create_time - 13 * 3600 * 1000 WHERE id = ?", p3);
        assertEquals(-31008, rpc("PerformTransaction", Map.of("id", "pm-3")).path("error").path("code").asInt());
        assertEquals("cancelled", jdbc.queryForObject("SELECT status FROM payments WHERE id = ?", String.class, p3));

        // Two paid payments stack.
        long p4 = newPayment("payme"), p5 = newPayment("payme");
        for (long p : new long[] {p4, p5}) {
            rpc("CreateTransaction", Map.of("id", "pm-x" + p, "time", 1, "amount", AMOUNT, "account", Map.of("order_id", String.valueOf(p))));
            rpc("PerformTransaction", Map.of("id", "pm-x" + p));
        }
        assertTrue(proDaysLeft() > 59.9 && proDaysLeft() < 60.1, "two payments = ~60 days");

        var bad = server.send(server.builder("/api/payme").header("Content-Type", "application/json")
                .header("Authorization", AUTH).POST(java.net.http.HttpRequest.BodyPublishers.ofString("{not json")));
        assertEquals(-32700, bad.json().path("error").path("code").asInt());
    }

    static String md5(String s) throws Exception {
        return HexFormat.of().formatHex(MessageDigest.getInstance("MD5").digest(s.getBytes(StandardCharsets.UTF_8)));
    }

    Map<String, String> click(long order, String trans, String action, String prepareId, String amount, String error) throws Exception {
        Map<String, String> f = new LinkedHashMap<>();
        f.put("click_trans_id", trans);
        f.put("service_id", "111");
        f.put("click_paydoc_id", "1");
        f.put("merchant_trans_id", String.valueOf(order));
        f.put("amount", amount);
        f.put("action", action);
        f.put("error", error);
        f.put("error_note", "Success");
        f.put("sign_time", "2026-11-29 10:00:00");
        if (prepareId != null) f.put("merchant_prepare_id", prepareId);
        f.put("sign_string", md5(trans + "111" + "click-secret" + order + (prepareId == null ? "" : prepareId) + amount + action + "2026-11-29 10:00:00"));
        return f;
    }

    @Test
    void click() throws Exception {
        long c1 = newPayment("click");
        var f = click(c1, "777", "0", null, "49000.00", "0");
        Map<String, String> badSign = new LinkedHashMap<>(f);
        badSign.put("sign_string", "bad");
        assertEquals(-1, server.postForm("/api/click/prepare", badSign).json().path("error").asInt());
        assertEquals(-2, server.postForm("/api/click/prepare", click(c1, "777", "0", null, "1000.00", "0")).json().path("error").asInt());
        var r = server.postForm("/api/click/prepare", f).json();
        assertEquals(0, r.path("error").asInt());
        assertEquals(c1, r.path("merchant_prepare_id").asLong());
        assertTrue(r.path("merchant_prepare_id").isNumber(), "Click expects an integer");
        assertEquals(777, r.path("click_trans_id").asLong());

        r = server.postForm("/api/click/complete", click(c1, "777", "1", String.valueOf(c1), "49000.00", "0")).json();
        assertEquals(0, r.path("error").asInt());
        assertEquals(c1, r.path("merchant_confirm_id").asLong());
        assertEquals("pro", plan());
        assertTrue(proDaysLeft() > 29.9);
        assertEquals(-4, server.postForm("/api/click/complete", click(c1, "777", "1", String.valueOf(c1), "49000.00", "0")).json().path("error").asInt());

        long c2 = newPayment("click");
        server.postForm("/api/click/prepare", click(c2, "888", "0", null, "49000.00", "0"));
        assertEquals(-9, server.postForm("/api/click/complete", click(c2, "888", "1", String.valueOf(c2), "49000.00", "-5017")).json().path("error").asInt());
        assertEquals(-8, server.postForm("/api/click/prepare", Map.of("click_trans_id", "1")).json().path("error").asInt());
    }

    @Test
    void uzum() throws Exception {
        final String[] status = {"REGISTERED"};
        MockApi.on("/api/v1/payment/register", call -> new MockApi.Reply(200, Map.of("errorCode", 0, "result",
                Map.of("orderId", "aaaaaaaa-0000-0000-0000-000000000001", "paymentRedirectUrl", "https://pay.uzum.test/form/1"))));
        MockApi.on("/api/v1/payment/getOrderStatus", call -> new MockApi.Reply(200, Map.of("errorCode", 0, "result", Map.of(
                "orderId", call.json().path("orderId").asText(), "status", status[0],
                "merchantOrderId", currentUzumPayment(),
                "completedAmount", "COMPLETED".equals(status[0]) ? AMOUNT : 0))));

        Browser student = new Browser(port);
        student.ip = "10.7.0.1";
        String sid = student.signUp("uzum@example.com");
        userId = sid;
        int before = MockApi.callsTo("/api/v1/payment/register").size();
        var start = student.post("/api/checkout", Map.of("provider", "uzum"));
        assertEquals(200, start.status(), start.text());
        assertEquals("https://pay.uzum.test/form/1", start.json().path("url").asText());
        var reg = MockApi.callsTo("/api/v1/payment/register").get(before);
        assertTrue(reg.headers().containsKey("x-terminal-id") && reg.headers().containsKey("x-api-key"));
        assertEquals(AMOUNT, reg.json().path("amount").asLong());
        assertEquals(860, reg.json().path("currency").asInt());
        assertEquals("ONE_STEP", reg.json().path("paymentParams").path("payType").asText());
        long pid = Long.parseLong(currentUzumPayment());
        assertEquals(String.valueOf(pid), reg.json().path("orderNumber").asText());

        Map<String, Object> cb = Map.of("orderId", "aaaaaaaa-0000-0000-0000-000000000001", "orderNumber", String.valueOf(pid), "operationState", "SUCCESS");
        status[0] = "DECLINED";
        assertEquals(200, server.post("/api/uzum/callback", cb).status());
        assertEquals("free", plan(), "a callback saying SUCCESS is not trusted on its own");

        jdbc.update("UPDATE payments SET status = 'pending' WHERE id = ?", pid);
        status[0] = "COMPLETED";
        server.post("/api/uzum/callback", cb);
        assertEquals("pro", plan());
        server.post("/api/uzum/callback", cb);
        assertTrue(proDaysLeft() < 30.1, "repeated callback does not add days twice");
        assertEquals(200, server.post("/api/uzum/callback", Map.of("orderId", "bbbb", "orderNumber", String.valueOf(pid))).status());

        status[0] = "REFUNDED";
        server.post("/api/uzum/callback", cb);
        assertEquals("free", plan(), "refund takes Pro back");
    }

    private String currentUzumPayment() {
        return String.valueOf(jdbc.queryForObject("SELECT max(id) FROM payments WHERE provider = 'uzum'", Long.class));
    }
}

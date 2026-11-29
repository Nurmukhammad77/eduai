package uz.eduai.payments;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Base64;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RestController;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

import uz.eduai.core.Db;
import uz.eduai.core.Ids;
import uz.eduai.core.Settings;

/**
 * /api/payme — Payme Merchant API (JSON-RPC). Payme's servers call this; students never do.
 * Auth: HTTP Basic "Paycom:PAYME_KEY". Amounts are in tiyin, times in milliseconds.
 */
@RestController
public class PaymeController {

    private static final Logger log = LoggerFactory.getLogger(PaymeController.class);
    private static final long TIMEOUT_MS = 12L * 60 * 60 * 1000; // a created transaction expires after 12 hours

    private static Map<String, String> msg(String ru, String uz, String en) {
        return Map.of("ru", ru, "uz", uz, "en", en);
    }

    private static final Map<String, String> AUTH = msg("Недостаточно привилегий", "Ruxsat yo‘q", "Insufficient privileges");
    private static final Map<String, String> AMOUNT = msg("Неверная сумма", "Noto‘g‘ri summa", "Invalid amount");
    private static final Map<String, String> ORDER = msg("Заказ не найден", "Buyurtma topilmadi", "Order not found");
    private static final Map<String, String> BUSY = msg("Заказ уже оплачивается или оплачен", "Buyurtma to‘lanmoqda yoki to‘langan", "Order is already being paid or paid");
    private static final Map<String, String> TXN = msg("Транзакция не найдена", "Tranzaksiya topilmadi", "Transaction not found");
    private static final Map<String, String> PERFORM = msg("Невозможно выполнить операцию", "Amalni bajarib bo‘lmaydi", "Unable to perform operation");
    private static final Map<String, String> METHOD = msg("Метод не найден", "Metod topilmadi", "Method not found");
    private static final Map<String, String> PARSE = msg("Ошибка разбора JSON", "JSON xatosi", "JSON parse error");
    private static final Map<String, String> SYSTEM = msg("Системная ошибка", "Tizim xatosi", "System error");

    /** A Payme error answer. Returned (not thrown) when changes before it must be kept. */
    static final class RpcError extends RuntimeException {
        final int code;
        final Map<String, String> message;
        final Object data;

        RpcError(int code, Map<String, String> message, Object data) {
            super(message.get("en"));
            this.code = code;
            this.message = message;
            this.data = data;
        }
    }

    private final Db db;
    private final Settings settings;
    private final PaymentService payments;
    private final ObjectMapper json;

    public PaymeController(Db db, Settings settings, PaymentService payments, ObjectMapper json) {
        this.db = db;
        this.settings = settings;
        this.payments = payments;
        this.json = json;
    }

    @PostMapping("/api/payme")
    public Map<String, Object> rpc(@RequestBody(required = false) String raw,
                                   @RequestHeader(value = "Authorization", required = false) String authorization) {
        JsonNode body;
        try {
            body = json.readTree(raw == null ? "" : raw);
            if (body == null || !body.isObject()) throw new IllegalArgumentException();
        } catch (Exception e) {
            return error(null, -32700, PARSE, null);
        }
        Object id = body.has("id") ? json.convertValue(body.get("id"), Object.class) : null;
        if (!authorized(authorization)) return error(id, -32504, AUTH, null);

        String method = body.path("method").asText("");
        JsonNode params = body.path("params");
        try {
            Object result = switch (method) {
                case "CheckPerformTransaction" -> checkPerform(params);
                case "CreateTransaction" -> create(params);
                case "PerformTransaction" -> perform(params);
                case "CancelTransaction" -> cancel(params);
                case "CheckTransaction" -> db.inTransaction(() -> view(findTxn(params.path("id").asText())));
                case "GetStatement" -> statement(params);
                default -> throw new RpcError(-32601, METHOD, method);
            };
            if (result instanceof RpcError e) return error(id, e.code, e.message, e.data);
            Map<String, Object> out = new LinkedHashMap<>();
            out.put("jsonrpc", "2.0");
            out.put("id", id);
            out.put("result", result);
            return out;
        } catch (RpcError e) {
            return error(id, e.code, e.message, e.data);
        } catch (Exception e) {
            log.error("[payme] {}", method, e);
            return error(id, -32400, SYSTEM, null);
        }
    }

    private boolean authorized(String header) {
        String key = settings.get("PAYME_KEY");
        if (key == null || header == null || !header.startsWith("Basic ")) return false;
        String expected = "Basic " + Base64.getEncoder().encodeToString(("Paycom:" + key).getBytes(StandardCharsets.UTF_8));
        return Ids.safeEquals(header, expected);
    }

    private static Map<String, Object> error(Object id, int code, Map<String, String> message, Object data) {
        Map<String, Object> err = new LinkedHashMap<>();
        err.put("code", code);
        err.put("message", message);
        if (data != null) err.put("data", data);
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("jsonrpc", "2.0");
        out.put("id", id);
        out.put("error", err);
        return out;
    }

    // ---------- methods ----------

    private Object checkPerform(JsonNode params) {
        return db.inTransaction(() -> {
            Map<String, Object> p = checkOrder(params);
            if (!"created".equals(p.get("status"))) throw new RpcError(-31051, BUSY, "order_id");
            return Map.of("allow", true);
        });
    }

    private Object create(JsonNode params) {
        String txnId = params.path("id").asText("");
        return db.inTransaction(() -> {
            Map<String, Object> existing = db.row(
                    "SELECT * FROM payments WHERE provider = 'payme' AND provider_txn_id = ? FOR UPDATE", txnId);
            long now = System.currentTimeMillis();
            if (existing != null) {
                if (state(existing) != 1) throw new RpcError(-31008, PERFORM, null);
                if (now - num(existing.get("provider_create_time")) > TIMEOUT_MS) return cancelExpired(existing);
                return Map.of("create_time", num(existing.get("provider_create_time")),
                        "transaction", String.valueOf(existing.get("id")), "state", 1);
            }
            Map<String, Object> p = checkOrder(params);
            if (!"created".equals(p.get("status"))) throw new RpcError(-31051, BUSY, "order_id");
            long time = params.path("time").asLong(now);
            db.update("""
                    UPDATE payments SET status = 'pending', provider_txn_id = ?, provider_state = 1,
                           provider_time = ?, provider_create_time = ? WHERE id = ?""",
                    txnId, time == 0 ? now : time, now, p.get("id"));
            return Map.of("create_time", now, "transaction", String.valueOf(p.get("id")), "state", 1);
        });
    }

    private Object perform(JsonNode params) {
        return db.inTransaction(() -> {
            Map<String, Object> p = findTxn(params.path("id").asText(""));
            if (state(p) == 2) {
                return Map.of("transaction", String.valueOf(p.get("id")), "perform_time", num(p.get("perform_time")), "state", 2);
            }
            if (state(p) != 1) throw new RpcError(-31008, PERFORM, null);
            long now = System.currentTimeMillis();
            if (now - num(p.get("provider_create_time")) > TIMEOUT_MS) return cancelExpired(p);
            db.update("UPDATE payments SET provider_state = 2, perform_time = ? WHERE id = ?", now, p.get("id"));
            payments.markPaid(Db.toLong(p.get("id")));
            return Map.of("transaction", String.valueOf(p.get("id")), "perform_time", now, "state", 2);
        });
    }

    private Object cancel(JsonNode params) {
        return db.inTransaction(() -> {
            Map<String, Object> p = findTxn(params.path("id").asText(""));
            int st = state(p);
            if (st == -1 || st == -2) {
                return Map.of("transaction", String.valueOf(p.get("id")), "cancel_time", num(p.get("cancel_time")), "state", st);
            }
            long now = System.currentTimeMillis();
            int next = st == 2 ? -2 : -1;
            if (next == -2) payments.revokePaid(Db.toLong(p.get("id")));
            Integer reason = params.path("reason").isInt() ? params.path("reason").asInt() : null;
            db.update("""
                    UPDATE payments SET provider_state = ?, cancel_time = ?, cancel_reason = ?, status = 'cancelled'
                    WHERE id = ?""", next, now, reason, p.get("id"));
            return Map.of("transaction", String.valueOf(p.get("id")), "cancel_time", now, "state", next);
        });
    }

    private Object statement(JsonNode params) {
        List<Map<String, Object>> txns = new ArrayList<>();
        for (Map<String, Object> p : db.rows("""
                SELECT * FROM payments WHERE provider = 'payme' AND provider_txn_id IS NOT NULL
                  AND provider_time BETWEEN ? AND ? ORDER BY provider_time""",
                params.path("from").asLong(0), params.path("to").asLong(0))) {
            Map<String, Object> t = new LinkedHashMap<>();
            t.put("id", p.get("provider_txn_id"));
            t.put("time", num(p.get("provider_time")));
            t.put("amount", Db.toLong(p.get("amount")) * 100);
            t.put("account", Map.of("order_id", String.valueOf(p.get("id"))));
            t.putAll(view(p));
            txns.add(t);
        }
        return Map.of("transactions", txns);
    }

    // ---------- helpers ----------

    /** The order in account.order_id, checked against the amount (locked for update). */
    private Map<String, Object> checkOrder(JsonNode params) {
        String orderId = params.path("account").path("order_id").asText("");
        if (!orderId.matches("\\d{1,18}")) throw new RpcError(-31050, ORDER, "order_id");
        Map<String, Object> p = db.row("SELECT * FROM payments WHERE id = ? FOR UPDATE", Long.parseLong(orderId));
        if (p == null || !"payme".equals(p.get("provider"))) throw new RpcError(-31050, ORDER, "order_id");
        if (params.path("amount").asLong(-1) != Db.toLong(p.get("amount")) * 100) throw new RpcError(-31001, AMOUNT, null);
        return p;
    }

    private Map<String, Object> findTxn(String txnId) {
        Map<String, Object> p = db.row("SELECT * FROM payments WHERE provider = 'payme' AND provider_txn_id = ? FOR UPDATE", txnId);
        if (p == null) throw new RpcError(-31003, TXN, null);
        return p;
    }

    /** Cancels a transaction older than 12 hours; the change is kept and Payme gets -31008. */
    private RpcError cancelExpired(Map<String, Object> p) {
        db.update("""
                UPDATE payments SET provider_state = -1, cancel_time = ?, cancel_reason = 4, status = 'cancelled'
                WHERE id = ?""", System.currentTimeMillis(), p.get("id"));
        return new RpcError(-31008, PERFORM, null);
    }

    private static Map<String, Object> view(Map<String, Object> p) {
        Map<String, Object> v = new LinkedHashMap<>();
        v.put("create_time", num(p.get("provider_create_time")));
        v.put("perform_time", num(p.get("perform_time")));
        v.put("cancel_time", num(p.get("cancel_time")));
        v.put("transaction", String.valueOf(p.get("id")));
        v.put("state", p.get("provider_state"));
        v.put("reason", p.get("cancel_reason"));
        return v;
    }

    private static int state(Map<String, Object> p) {
        return p.get("provider_state") == null ? 0 : Db.toInt(p.get("provider_state"));
    }

    private static long num(Object value) {
        return value == null ? 0 : Db.toLong(value);
    }
}

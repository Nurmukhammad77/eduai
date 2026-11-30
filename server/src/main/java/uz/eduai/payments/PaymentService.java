package uz.eduai.payments;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.Map;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

import uz.eduai.core.Db;
import uz.eduai.core.Settings;
import uz.eduai.notify.Notifications;

/**
 * Shared payment logic: granting or taking back Pro when a payment completes or is
 * refunded, and the Uzum Checkout API (https://developer.uzumbank.uz/en/checkout/).
 */
@Service
public class PaymentService {

    private static final Logger log = LoggerFactory.getLogger(PaymentService.class);

    private final Db db;
    private final Settings settings;
    private final ObjectMapper json;
    private final HttpClient http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(10)).build();

    private final Notifications notifications;

    public PaymentService(Db db, Settings settings, ObjectMapper json, Notifications notifications) {
        this.notifications = notifications;
        this.db = db;
        this.settings = settings;
        this.json = json;
    }

    /**
     * Marks a payment paid and extends Pro by its number of days (payments stack).
     * Safe to call twice: the second call does nothing. Joins the current transaction.
     */
    public boolean markPaid(long paymentId) {
        return db.inTransaction(() -> {
            Map<String, Object> p = db.row("""
                    UPDATE payments SET status = 'paid', paid_at = NOW()
                    WHERE id = ? AND status <> 'paid' RETURNING user_id, days""", paymentId);
            if (p == null) return false;
            if (p.get("user_id") == null) return true; // the account was deleted: record the payment, no plan to extend
            db.update("""
                    INSERT INTO user_plans (user_id, plan, pro_until, updated_at)
                    VALUES (?, 'pro', NOW() + make_interval(days => ?), NOW())
                    ON CONFLICT (user_id) DO UPDATE
                      SET plan = 'pro',
                          pro_until = GREATEST(COALESCE(user_plans.pro_until, NOW()), NOW()) + make_interval(days => ?),
                          updated_at = NOW()""", p.get("user_id"), p.get("days"), p.get("days"));
            notifications.paymentReceipt(paymentId); // emailed after the transaction commits
            return true;
        });
    }

    /** Takes back the days of a refunded payment. */
    public boolean revokePaid(long paymentId) {
        return db.inTransaction(() -> {
            Map<String, Object> p = db.row("""
                    UPDATE payments SET status = 'cancelled' WHERE id = ? AND status = 'paid' RETURNING user_id, days""", paymentId);
            if (p == null) return false;
            if (p.get("user_id") == null) return true;
            db.update("""
                    UPDATE user_plans SET pro_until = pro_until - make_interval(days => ?), updated_at = NOW()
                    WHERE user_id = ? AND pro_until IS NOT NULL""", p.get("days"), p.get("user_id"));
            return true;
        });
    }

    // ---------- Uzum ----------

    private JsonNode uzumCall(String path, Map<String, Object> body) throws Exception {
        HttpRequest req = HttpRequest.newBuilder(URI.create(settings.get("UZUM_API_URL").replaceAll("/+$", "") + path))
                .timeout(Duration.ofSeconds(20))
                .header("Content-Type", "application/json")
                .header("Content-Language", "uz-UZ")
                .header("X-Terminal-Id", settings.get("UZUM_TERMINAL_ID"))
                .header("X-API-Key", settings.get("UZUM_API_KEY"))
                .POST(HttpRequest.BodyPublishers.ofString(json.writeValueAsString(body)))
                .build();
        HttpResponse<String> res = http.send(req, HttpResponse.BodyHandlers.ofString());
        JsonNode data;
        try {
            data = json.readTree(res.body());
        } catch (Exception e) {
            data = json.createObjectNode();
        }
        if (res.statusCode() / 100 != 2 || data.path("errorCode").asInt(-1) != 0) {
            throw new IllegalStateException("Uzum " + path + " failed: HTTP " + res.statusCode()
                    + ", errorCode " + data.path("errorCode").asText() + ", " + data.path("message").asText(""));
        }
        return data.path("result");
    }

    /** Creates the Uzum order; returns { orderId, paymentRedirectUrl }. */
    public JsonNode uzumRegister(Map<String, Object> payment, String userId) throws Exception {
        long amount = Db.toLong(payment.get("amount"));
        String site = settings.siteUrl();
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("amount", amount * 100); // tiyin
        body.put("clientId", userId);
        body.put("currency", 860);
        body.put("paymentDetails", "EDUAI Pro — " + payment.get("days") + " kun");
        body.put("orderNumber", String.valueOf(payment.get("id")));
        body.put("successUrl", site + "/app?paid=uzum");
        body.put("failureUrl", site + "/pro?failed=1");
        body.put("viewType", "REDIRECT");
        body.put("paymentParams", Map.of("operationType", "PAYMENT", "payType", "ONE_STEP"));
        body.put("sessionTimeoutSecs", 1800);
        return uzumCall("/api/v1/payment/register", body);
    }

    /**
     * Asks Uzum for the real status of a payment and applies it. Callbacks are not
     * signed, so this server-side check is what actually grants Pro.
     */
    public String uzumSync(Map<String, Object> payment) throws Exception {
        String status = (String) payment.get("status");
        if (!settings.uzumEnabled() || !"uzum".equals(payment.get("provider")) || payment.get("provider_txn_id") == null) return status;
        long id = Db.toLong(payment.get("id"));
        JsonNode order = uzumCall("/api/v1/payment/getOrderStatus", Map.of("orderId", payment.get("provider_txn_id")));
        if (!String.valueOf(id).equals(order.path("merchantOrderId").asText())) {
            log.error("[uzum] order number mismatch for payment {}", id);
            return status;
        }
        boolean paidEnough = order.path("completedAmount").asLong(0) >= Db.toLong(payment.get("amount")) * 100;
        switch (order.path("status").asText()) {
            case "COMPLETED" -> {
                if (paidEnough) {
                    markPaid(id);
                    return "paid";
                }
            }
            case "REFUNDED", "REVERSED" -> {
                revokePaid(id);
                db.update("UPDATE payments SET status = 'cancelled' WHERE id = ? AND status <> 'paid'", id);
                return "cancelled";
            }
            case "DECLINED" -> {
                db.update("UPDATE payments SET status = 'cancelled' WHERE id = ? AND status IN ('created', 'pending')", id);
                return "cancelled";
            }
            default -> { }
        }
        return status;
    }
}

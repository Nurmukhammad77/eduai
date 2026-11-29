package uz.eduai.payments;

import java.util.Map;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

import uz.eduai.core.Db;

/**
 * /api/uzum/callback — Uzum Checkout callback. The callback is not signed, so it
 * only tells us *which* payment to re-check; Pro is granted after asking Uzum
 * directly for the order status (PaymentService.uzumSync).
 */
@RestController
public class UzumController {

    private static final Logger log = LoggerFactory.getLogger(UzumController.class);

    private final Db db;
    private final PaymentService payments;
    private final ObjectMapper json;

    public UzumController(Db db, PaymentService payments, ObjectMapper json) {
        this.db = db;
        this.payments = payments;
        this.json = json;
    }

    @PostMapping("/api/uzum/callback")
    public ResponseEntity<Map<String, Object>> callback(@RequestBody(required = false) String raw) {
        JsonNode body;
        try {
            body = json.readTree(raw == null ? "" : raw);
            if (body == null || !body.isObject()) throw new IllegalArgumentException();
        } catch (Exception e) {
            return ResponseEntity.status(400).body(Map.of("ok", false));
        }
        String paymentId = body.path("orderNumber").asText("");
        String uzumOrderId = body.path("orderId").isTextual() ? body.path("orderId").asText() : "";
        if (paymentId.matches("\\d{1,18}") && !uzumOrderId.isEmpty()) {
            Map<String, Object> payment = db.row("""
                    SELECT * FROM payments WHERE id = ? AND provider = 'uzum' AND provider_txn_id = ?""",
                    Long.parseLong(paymentId), uzumOrderId);
            if (payment != null) {
                try {
                    payments.uzumSync(payment);
                } catch (Exception e) {
                    log.error("[uzum] status sync failed: {}", e.getMessage());
                    return ResponseEntity.status(500).body(Map.of("ok", false)); // Uzum retries up to 5 times
                }
            }
        }
        return ResponseEntity.ok(Map.of("ok", true));
    }
}

package uz.eduai.payments;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import uz.eduai.core.Db;
import uz.eduai.core.Ids;
import uz.eduai.core.Settings;

/**
 * /api/click/prepare and /api/click/complete — Click SHOP API.
 * Click's servers call these with form data signed with CLICK_SECRET_KEY (MD5).
 */
@RestController
public class ClickController {

    private static final Logger log = LoggerFactory.getLogger(ClickController.class);

    private record Err(int code, String note) {}

    private static final Err OK = new Err(0, "Success");
    private static final Err SIGN = new Err(-1, "SIGN CHECK FAILED!");
    private static final Err AMOUNT = new Err(-2, "Incorrect parameter amount");
    private static final Err ACTION = new Err(-3, "Action not found");
    private static final Err PAID = new Err(-4, "Already paid");
    private static final Err ORDER = new Err(-5, "User does not exist");
    private static final Err TXN = new Err(-6, "Transaction does not exist");
    private static final Err UPDATE_FAILED = new Err(-7, "Failed to update payment");
    private static final Err REQUEST = new Err(-8, "Error in request from click");
    private static final Err CANCELLED = new Err(-9, "Transaction cancelled");

    private final Db db;
    private final Settings settings;
    private final PaymentService payments;

    public ClickController(Db db, Settings settings, PaymentService payments) {
        this.db = db;
        this.settings = settings;
        this.payments = payments;
    }

    @PostMapping("/api/click/prepare")
    public Map<String, Object> prepare(@RequestParam Map<String, String> f) {
        return handle(f, false);
    }

    @PostMapping("/api/click/complete")
    public Map<String, Object> complete(@RequestParam Map<String, String> f) {
        return handle(f, true);
    }

    private Map<String, Object> handle(Map<String, String> f, boolean isComplete) {
        List<String> required = isComplete
                ? List.of("click_trans_id", "service_id", "merchant_trans_id", "amount", "action", "sign_time", "sign_string", "merchant_prepare_id")
                : List.of("click_trans_id", "service_id", "merchant_trans_id", "amount", "action", "sign_time", "sign_string");
        for (String k : required) if (!f.containsKey(k)) return answer(f, REQUEST, null, null);
        String secret = settings.get("CLICK_SECRET_KEY");
        if (secret == null || !f.get("service_id").equals(settings.get("CLICK_SERVICE_ID"))) return answer(f, REQUEST, null, null);
        if (!signOk(f, secret, isComplete)) return answer(f, SIGN, null, null);
        if (!f.get("action").equals(isComplete ? "1" : "0")) return answer(f, ACTION, null, null);
        String orderId = f.get("merchant_trans_id");
        if (!orderId.matches("\\d{1,18}")) return answer(f, ORDER, null, null);

        try {
            return db.inTransaction(() -> {
                Map<String, Object> p = db.row("SELECT * FROM payments WHERE id = ? FOR UPDATE", Long.parseLong(orderId));
                if (p == null || !"click".equals(p.get("provider"))) return answer(f, ORDER, null, null);
                double amount;
                try {
                    amount = Double.parseDouble(f.get("amount"));
                } catch (NumberFormatException e) {
                    return answer(f, AMOUNT, null, null);
                }
                if (Math.abs(amount - Db.toLong(p.get("amount"))) > 0.009) return answer(f, AMOUNT, null, null);
                if ("paid".equals(p.get("status"))) return answer(f, PAID, null, null);
                if ("cancelled".equals(p.get("status"))) return answer(f, CANCELLED, null, null);
                long id = Db.toLong(p.get("id"));

                if (!isComplete) {
                    db.update("UPDATE payments SET status = 'pending', provider_txn_id = ? WHERE id = ?", f.get("click_trans_id"), id);
                    return answer(f, OK, "merchant_prepare_id", id);
                }
                if (!String.valueOf(id).equals(f.get("merchant_prepare_id")) || !f.get("click_trans_id").equals(p.get("provider_txn_id"))) {
                    return answer(f, TXN, null, null);
                }
                int clickError;
                try {
                    clickError = Integer.parseInt(f.getOrDefault("error", "0"));
                } catch (NumberFormatException e) {
                    clickError = 0;
                }
                if (clickError < 0) {
                    db.update("UPDATE payments SET status = 'cancelled' WHERE id = ?", id);
                    return answer(f, CANCELLED, null, null);
                }
                payments.markPaid(id);
                return answer(f, OK, "merchant_confirm_id", id);
            });
        } catch (Exception e) {
            log.error("[click]", e);
            return answer(f, UPDATE_FAILED, null, null);
        }
    }

    private static boolean signOk(Map<String, String> f, String secret, boolean withPrepareId) {
        String data = f.get("click_trans_id") + f.get("service_id") + secret + f.get("merchant_trans_id")
                + (withPrepareId ? f.get("merchant_prepare_id") : "") + f.get("amount") + f.get("action") + f.get("sign_time");
        try {
            String expected = HexFormat.of().formatHex(MessageDigest.getInstance("MD5").digest(data.getBytes(StandardCharsets.UTF_8)));
            return Ids.safeEquals(f.get("sign_string").toLowerCase(), expected);
        } catch (Exception e) {
            return false;
        }
    }

    private static Map<String, Object> answer(Map<String, String> f, Err err, String extraKey, Object extraValue) {
        Map<String, Object> out = new LinkedHashMap<>();
        String trans = f.get("click_trans_id");
        out.put("click_trans_id", trans != null && trans.matches("\\d{1,18}") ? Long.parseLong(trans) : null);
        out.put("merchant_trans_id", f.get("merchant_trans_id"));
        if (extraKey != null) out.put(extraKey, extraValue);
        out.put("error", err.code());
        out.put("error_note", err.note());
        return out;
    }
}

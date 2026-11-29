package uz.eduai.payments;

import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.Base64;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import com.fasterxml.jackson.databind.JsonNode;

import uz.eduai.ai.UsageService;
import uz.eduai.auth.AuthUser;
import uz.eduai.core.ApiException;
import uz.eduai.core.Db;
import uz.eduai.core.Settings;

/**
 * /api/checkout
 *   GET  -> price, available providers, current plan, latest payment status
 *   POST -> { provider: "payme" | "click" | "uzum" } -> { url } to send the student to
 */
@RestController
@RequestMapping("/api/checkout")
public class CheckoutController {

    private static final Logger log = LoggerFactory.getLogger(CheckoutController.class);

    private final Db db;
    private final Settings settings;
    private final PaymentService payments;
    private final UsageService usage;

    public CheckoutController(Db db, Settings settings, PaymentService payments, UsageService usage) {
        this.db = db;
        this.settings = settings;
        this.payments = payments;
        this.usage = usage;
    }

    @GetMapping
    public Map<String, Object> status(AuthUser user) {
        Map<String, Object> latest = db.row("SELECT * FROM payments WHERE user_id = ? ORDER BY created_at DESC LIMIT 1", user.id());
        String status = latest == null ? null : (String) latest.get("status");
        if (latest != null && "uzum".equals(latest.get("provider")) && List.of("created", "pending").contains(status)) {
            try {
                status = payments.uzumSync(latest);
            } catch (Exception e) {
                log.error("[checkout] uzum status check failed: {}", e.getMessage());
            }
        }
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("price", settings.proPriceUzs());
        out.put("days", Settings.PRO_DAYS);
        out.put("providers", providers());
        out.put("usage", usage.read(user.id()));
        out.put("latest", latest == null ? null : Map.of("id", latest.get("id"), "provider", latest.get("provider"), "status", status));
        return out;
    }

    @PostMapping
    public Map<String, Object> start(AuthUser user, @RequestBody Map<String, Object> body) {
        Object provider = body.get("provider");
        if (!List.of("payme", "click", "uzum").contains(provider)) throw ApiException.error(400, "invalid_provider");
        if (!Boolean.TRUE.equals(providers().get(provider))) throw ApiException.error(503, "provider_not_configured");

        Map<String, Object> payment = db.row("""
                INSERT INTO payments (user_id, provider, amount, days) VALUES (?, ?, ?, ?)
                RETURNING id, provider, amount, days""", user.id(), provider, settings.proPriceUzs(), Settings.PRO_DAYS);
        long id = Db.toLong(payment.get("id"));
        try {
            if ("payme".equals(provider)) return Map.of("url", paymeUrl(id, Db.toLong(payment.get("amount"))));
            if ("click".equals(provider)) return Map.of("url", clickUrl(id, Db.toLong(payment.get("amount"))));
            JsonNode order = payments.uzumRegister(payment, user.id());
            db.update("UPDATE payments SET provider_txn_id = ?, status = 'pending' WHERE id = ?", order.path("orderId").asText(), id);
            return Map.of("url", order.path("paymentRedirectUrl").asText());
        } catch (Exception e) {
            log.error("[checkout] {} start failed: {}", provider, e.getMessage());
            db.update("UPDATE payments SET status = 'cancelled' WHERE id = ?", id);
            throw ApiException.error(502, "payment_start_failed");
        }
    }

    private Map<String, Object> providers() {
        return Map.of("payme", settings.paymeEnabled(), "click", settings.clickEnabled(), "uzum", settings.uzumEnabled());
    }

    private String paymeUrl(long id, long amount) {
        String base = "1".equals(settings.get("PAYME_TEST")) ? "https://test.paycom.uz" : "https://checkout.paycom.uz";
        String params = String.join(";",
                "m=" + settings.get("PAYME_MERCHANT_ID"),
                "ac.order_id=" + id,
                "a=" + amount * 100,
                "c=" + settings.siteUrl() + "/app?paid=payme",
                "l=uz");
        return base + "/" + Base64.getEncoder().encodeToString(params.getBytes(StandardCharsets.UTF_8));
    }

    private String clickUrl(long id, long amount) {
        return "https://my.click.uz/services/pay"
                + "?service_id=" + enc(settings.get("CLICK_SERVICE_ID"))
                + "&merchant_id=" + enc(settings.get("CLICK_MERCHANT_ID"))
                + "&amount=" + amount
                + "&transaction_param=" + id
                + "&return_url=" + enc(settings.siteUrl() + "/app?paid=click");
    }

    private static String enc(String value) {
        return URLEncoder.encode(value == null ? "" : value, StandardCharsets.UTF_8);
    }
}

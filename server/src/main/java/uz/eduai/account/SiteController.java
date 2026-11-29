package uz.eduai.account;

import java.net.URI;
import java.util.Map;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import jakarta.servlet.http.HttpServletRequest;
import uz.eduai.auth.MailService;
import uz.eduai.auth.RateLimiter;
import uz.eduai.core.ApiException;
import uz.eduai.core.Db;
import uz.eduai.core.Settings;
import uz.eduai.web.Client;

/** Public endpoints: which features are on, and the landing-page contact form. */
@RestController
public class SiteController {

    private static final Logger log = LoggerFactory.getLogger(SiteController.class);

    private final Settings settings;
    private final MailService mail;
    private final RateLimiter limits;
    private final Db db;

    public SiteController(Settings settings, MailService mail, RateLimiter limits, Db db) {
        this.settings = settings;
        this.mail = mail;
        this.limits = limits;
        this.db = db;
    }

    /** /api/config -> { google, passwordReset } (the pages show or hide those buttons). */
    @GetMapping("/api/config")
    public Map<String, Object> config() {
        return Map.of("google", settings.googleEnabled(), "passwordReset", mail.enabled());
    }

    /**
     * /api/contact — the "Savolingiz bormi?" form. Saved in contact_messages and,
     * when CONTACT_EMAIL and SMTP are set, also emailed to the owner.
     * The page sends it in the background; a browser without JavaScript is sent back to the page.
     */
    @PostMapping("/api/contact")
    public ResponseEntity<?> contact(@RequestParam Map<String, String> form, HttpServletRequest req) {
        boolean pageLoad = String.valueOf(req.getHeader("Accept")).contains("text/html");
        if (!String.valueOf(form.getOrDefault("bot-field", "")).isEmpty()) return done(pageLoad); // spam bot
        String name = clean(form.get("name"), 80);
        String contact = clean(form.get("contact"), 120);
        String plan = clean(form.get("plan"), 60);
        String message = clean(form.get("message"), 2000);
        if (name.isEmpty() || contact.isEmpty()) throw ApiException.error(400, "missing_fields");
        limits.check("contact:" + Client.ip(req), 3600, 5);

        db.update("INSERT INTO contact_messages (name, contact, plan, message, ip) VALUES (?, ?, ?, ?, ?)",
                name, contact, plan.isEmpty() ? null : plan, message.isEmpty() ? null : message, Client.ip(req));
        String owner = settings.get("CONTACT_EMAIL");
        if (owner != null && mail.enabled()) {
            try {
                mail.send(new MailService.Mail(owner, "EDUAI — yangi xabar: " + name,
                        "Ism: " + name + "\nAloqa: " + contact + "\nTarif: " + plan + "\n\n" + message, null));
            } catch (Exception e) {
                log.error("Contact email failed (the message is saved in the database)", e);
            }
        }
        return done(pageLoad);
    }

    private static ResponseEntity<?> done(boolean pageLoad) {
        if (pageLoad) return ResponseEntity.status(303).location(URI.create("/?yuborildi=1#aloqa")).build();
        return ResponseEntity.ok().contentType(MediaType.APPLICATION_JSON).body(Map.of("ok", true));
    }

    private static String clean(String value, int max) {
        String v = value == null ? "" : value.trim();
        return v.length() > max ? v.substring(0, max) : v;
    }
}

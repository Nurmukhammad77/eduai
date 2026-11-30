package uz.eduai.auth;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CopyOnWriteArrayList;

import com.fasterxml.jackson.databind.ObjectMapper;

import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.mail.javamail.MimeMessageHelper;
import org.springframework.stereotype.Service;
import org.springframework.web.util.HtmlUtils;

import jakarta.mail.internet.MimeMessage;
import uz.eduai.core.Settings;

/**
 * Outgoing email (password reset, contact form). Gmail SMTP by default:
 * SMTP_USER = Gmail address, SMTP_PASS = a Gmail "App password".
 * MAIL_TRANSPORT=json is for tests: messages are only collected in outbox.
 */
@Service
public class MailService {

    public record Mail(String to, String subject, String text, String html) {}

    /** Messages "sent" in test mode. */
    public final List<Mail> outbox = new CopyOnWriteArrayList<>();

    private final JavaMailSender sender;
    private final Settings settings;
    private final ObjectMapper json;
    private final HttpClient http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(10)).build();

    public MailService(JavaMailSender sender, Settings settings, ObjectMapper json) {
        this.sender = sender;
        this.settings = settings;
        this.json = json;
    }

    public boolean enabled() {
        return settings.mailEnabled();
    }

    public void send(Mail mail) throws Exception {
        if (settings.mailTestMode()) {
            outbox.add(mail);
            return;
        }
        if (settings.get("BREVO_API_KEY") != null) {
            sendWithBrevo(mail);
            return;
        }
        MimeMessage message = sender.createMimeMessage();
        MimeMessageHelper helper = new MimeMessageHelper(message, true, "UTF-8");
        helper.setFrom(settings.get("SMTP_FROM", settings.get("SMTP_USER")), "EDUAI");
        helper.setTo(mail.to());
        helper.setSubject(mail.subject());
        if (mail.html() != null) helper.setText(mail.text(), mail.html());
        else helper.setText(mail.text());
        sender.send(message);
    }

    /**
     * Sends through Brevo's HTTPS API (https://api.brevo.com). Needed on hosts that block
     * SMTP ports, such as Render's free plan. BREVO_API_KEY + MAIL_FROM (a sender address
     * verified in Brevo, e.g. your Gmail).
     */
    private void sendWithBrevo(Mail mail) throws Exception {
        String from = settings.get("MAIL_FROM", settings.get("SMTP_FROM", settings.get("SMTP_USER")));
        if (from == null) throw new IllegalStateException("MAIL_FROM is not set");
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("sender", Map.of("name", "EDUAI", "email", from));
        body.put("to", List.of(Map.of("email", mail.to())));
        body.put("subject", mail.subject());
        body.put("textContent", mail.text());
        if (mail.html() != null) body.put("htmlContent", mail.html());
        HttpRequest req = HttpRequest.newBuilder(URI.create(settings.get("BREVO_API_URL", "https://api.brevo.com/v3/smtp/email")))
                .timeout(Duration.ofSeconds(20))
                .header("api-key", settings.get("BREVO_API_KEY"))
                .header("Content-Type", "application/json")
                .header("Accept", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString(json.writeValueAsString(body)))
                .build();
        HttpResponse<String> res = http.send(req, HttpResponse.BodyHandlers.ofString());
        if (res.statusCode() / 100 != 2) {
            throw new IllegalStateException("Brevo HTTP " + res.statusCode() + ": "
                    + res.body().substring(0, Math.min(300, res.body().length())));
        }
    }

    public static Mail verifyEmail(String to, String name, String url) {
        String greeting = name == null || name.isBlank() ? "Salom!" : "Salom, " + name + "!";
        String text = greeting + "\n\nEDUAI hisobingizdagi emailni tasdiqlash uchun havolani oching (24 soat amal qiladi):\n"
                + url + "\n\nAgar EDUAI'da ro‘yxatdan o‘tmagan bo‘lsangiz, bu xatni e’tiborsiz qoldiring.\n\nEDUAI";
        String html = """
                <div style="font-family:Arial,sans-serif;max-width:480px;margin:0 auto;padding:24px;color:#25262B">
                  <p style="font-size:20px;font-weight:700;margin:0 0 16px">EDU<span style="color:#2E4268">AI</span></p>
                  <p>%s</p>
                  <p>EDUAI hisobingizdagi emailni tasdiqlash uchun tugmani bosing. Havola <strong>24 soat</strong> amal qiladi.</p>
                  <p style="margin:28px 0"><a href="%s" style="background:#2E4268;color:#fff;padding:14px 24px;border-radius:999px;text-decoration:none;font-weight:600">Emailni tasdiqlash</a></p>
                  <p style="color:#5B5D66;font-size:14px">Agar EDUAI'da ro‘yxatdan o‘tmagan bo‘lsangiz, bu xatni e’tiborsiz qoldiring.</p>
                </div>""".formatted(HtmlUtils.htmlEscape(greeting), HtmlUtils.htmlEscape(url));
        return new Mail(to, "EDUAI — emailingizni tasdiqlang", text, html);
    }

    public static Mail resetPassword(String to, String name, String url) {
        String greeting = name == null || name.isBlank() ? "Salom!" : "Salom, " + name + "!";
        String text = greeting + "\n\nEDUAI hisobingiz parolini tiklash uchun quyidagi havolani oching (1 soat amal qiladi):\n"
                + url + "\n\nAgar buni siz so‘ramagan bo‘lsangiz, bu xatni e’tiborsiz qoldiring — parolingiz o‘zgarmaydi.\n\nEDUAI";
        String html = """
                <div style="font-family:Arial,sans-serif;max-width:480px;margin:0 auto;padding:24px;color:#25262B">
                  <p style="font-size:20px;font-weight:700;margin:0 0 16px">EDU<span style="color:#2E4268">AI</span></p>
                  <p>%s</p>
                  <p>EDUAI hisobingiz parolini tiklash uchun tugmani bosing. Havola <strong>1 soat</strong> amal qiladi.</p>
                  <p style="margin:28px 0"><a href="%s" style="background:#2E4268;color:#fff;padding:14px 24px;border-radius:999px;text-decoration:none;font-weight:600">Yangi parol o‘rnatish</a></p>
                  <p style="color:#5B5D66;font-size:14px">Agar buni siz so‘ramagan bo‘lsangiz, bu xatni e’tiborsiz qoldiring — parolingiz o‘zgarmaydi.</p>
                </div>""".formatted(HtmlUtils.htmlEscape(greeting), HtmlUtils.htmlEscape(url));
        return new Mail(to, "EDUAI — parolni tiklash", text, html);
    }
}

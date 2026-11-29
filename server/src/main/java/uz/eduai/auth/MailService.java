package uz.eduai.auth;

import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;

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

    public MailService(JavaMailSender sender, Settings settings) {
        this.sender = sender;
        this.settings = settings;
    }

    public boolean enabled() {
        return settings.mailEnabled();
    }

    public void send(Mail mail) throws Exception {
        if (settings.mailTestMode()) {
            outbox.add(mail);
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

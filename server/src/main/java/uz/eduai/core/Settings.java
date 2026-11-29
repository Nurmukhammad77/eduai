package uz.eduai.core;

import java.net.URI;

import org.springframework.core.env.Environment;
import org.springframework.stereotype.Component;

/**
 * All configuration in one place. Names are the same environment variables the
 * old Netlify version used, so the same keys can be copied across.
 */
@Component
public class Settings {

    private final Environment env;

    public Settings(Environment env) {
        this.env = env;
    }

    public String get(String name) {
        String value = env.getProperty(name);
        return value == null || value.isBlank() ? null : value.trim();
    }

    public String get(String name, String fallback) {
        String value = get(name);
        return value == null ? fallback : value;
    }

    public int getInt(String name, int fallback) {
        String value = get(name);
        try {
            return value == null ? fallback : Integer.parseInt(value);
        } catch (NumberFormatException e) {
            return fallback;
        }
    }

    public boolean has(String... names) {
        for (String n : names) if (get(n) == null) return false;
        return true;
    }

    // ---------- site ----------

    /** Public address of the site, e.g. https://eduai.uz (no trailing slash). */
    public String siteUrl() {
        // RENDER_EXTERNAL_URL is set automatically on Render (https://name.onrender.com).
        String url = get("SITE_URL", get("URL", get("RENDER_EXTERNAL_URL", "http://localhost:" + get("PORT", "8080"))));
        return url.replaceAll("/+$", "");
    }

    public String siteOrigin() {
        URI uri = URI.create(siteUrl());
        return uri.getScheme() + "://" + uri.getAuthority();
    }

    public boolean secureCookies() {
        return siteUrl().startsWith("https://");
    }

    // ---------- limits ----------

    public static final int FREE_LIMIT = 3;

    public int proDailyLimit() { return getInt("PRO_DAILY_LIMIT", 30); }
    public int freeDeviceLimit() { return getInt("FREE_DEVICE_LIMIT", 3); }
    public int freeIpDaily() { return getInt("FREE_IP_DAILY", 20); }
    public int freeGlobalDaily() { return getInt("FREE_GLOBAL_DAILY", 300); }

    // ---------- features ----------

    public boolean googleEnabled() { return has("GOOGLE_CLIENT_ID", "GOOGLE_CLIENT_SECRET"); }

    public boolean mailTestMode() { return "json".equals(get("MAIL_TRANSPORT")); }

    public boolean mailEnabled() {
        return mailTestMode() || has("BREVO_API_KEY") || has("SMTP_USER", "SMTP_PASS");
    }

    public boolean aiConfigured() { return get("ANTHROPIC_API_KEY") != null; }

    public String aiModel() { return get("AI_MODEL", "claude-opus-5-5"); }

    // ---------- payments ----------

    public long proPriceUzs() { return getInt("PRO_PRICE_UZS", 49000); }

    public static final int PRO_DAYS = 30;

    public boolean paymeEnabled() { return has("PAYME_MERCHANT_ID", "PAYME_KEY"); }
    public boolean clickEnabled() { return has("CLICK_SERVICE_ID", "CLICK_MERCHANT_ID", "CLICK_SECRET_KEY"); }
    public boolean uzumEnabled() { return has("UZUM_API_URL", "UZUM_TERMINAL_ID", "UZUM_API_KEY"); }
}

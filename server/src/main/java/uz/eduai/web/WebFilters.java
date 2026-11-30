package uz.eduai.web;

import java.io.IOException;
import java.time.Duration;
import java.util.Set;
import java.util.UUID;

import org.springframework.boot.web.servlet.FilterRegistrationBean;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.Ordered;
import org.springframework.http.ResponseCookie;
import org.springframework.web.filter.OncePerRequestFilter;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import uz.eduai.core.Settings;

/** Filters that run on every request. */
@Configuration
public class WebFilters {

    /** Server-to-server callbacks (payment systems): they send no browser Origin. */
    private static final Set<String> CALLBACKS = Set.of("/api/payme", "/api/click/prepare", "/api/click/complete", "/api/uzum/callback");

    /** Security headers (what netlify.toml set before). */
    @Bean
    FilterRegistrationBean<OncePerRequestFilter> securityHeaders(Settings settings) {
        OncePerRequestFilter filter = new OncePerRequestFilter() {
            @Override
            protected void doFilterInternal(HttpServletRequest req, HttpServletResponse res, FilterChain chain)
                    throws ServletException, IOException {
                res.setHeader("X-Content-Type-Options", "nosniff");
                res.setHeader("X-Frame-Options", "DENY");
                res.setHeader("Referrer-Policy", "strict-origin-when-cross-origin");
                res.setHeader("Permissions-Policy", "camera=(), microphone=(), geolocation=(), payment=()");
                // Scripts only from this site; even if someone slipped HTML into a page,
                // the browser would refuse to run it. Fonts from Google Fonts, avatars from Google.
                res.setHeader("Content-Security-Policy", String.join("; ",
                        "default-src 'self'",
                        "script-src 'self'",
                        "style-src 'self' 'unsafe-inline' https://fonts.googleapis.com",
                        "font-src 'self' https://fonts.gstatic.com",
                        "img-src 'self' data: https:",
                        "connect-src 'self'",
                        "object-src 'none'",
                        "base-uri 'self'",
                        "form-action 'self'",
                        "frame-ancestors 'none'"));
                if (settings.secureCookies()) res.setHeader("Strict-Transport-Security", "max-age=31536000");
                if (req.getRequestURI().startsWith("/api/")) res.setHeader("Cache-Control", "no-store");
                chain.doFilter(req, res);
            }
        };
        FilterRegistrationBean<OncePerRequestFilter> bean = new FilterRegistrationBean<>(filter);
        bean.setOrder(Ordered.HIGHEST_PRECEDENCE);
        return bean;
    }

    /**
     * Blocks cross-site form posts against the API (CSRF): a browser request that
     * changes something must come from this site's own pages.
     */
    @Bean
    FilterRegistrationBean<OncePerRequestFilter> originCheck(Settings settings) {
        OncePerRequestFilter filter = new OncePerRequestFilter() {
            @Override
            protected void doFilterInternal(HttpServletRequest req, HttpServletResponse res, FilterChain chain)
                    throws ServletException, IOException {
                String method = req.getMethod();
                String path = req.getRequestURI();
                boolean changes = !("GET".equals(method) || "HEAD".equals(method) || "OPTIONS".equals(method));
                String origin = req.getHeader("Origin");
                if (changes && path.startsWith("/api/") && !CALLBACKS.contains(path)
                        && origin != null && !trusted(settings, origin)) {
                    res.setStatus(403);
                    res.setContentType("application/json");
                    res.getWriter().write("{\"error\":\"invalid_origin\"}");
                    return;
                }
                chain.doFilter(req, res);
            }
        };
        FilterRegistrationBean<OncePerRequestFilter> bean = new FilterRegistrationBean<>(filter);
        bean.setOrder(Ordered.HIGHEST_PRECEDENCE + 1);
        return bean;
    }

    static boolean trusted(Settings settings, String origin) {
        if (origin.equals(settings.siteOrigin())) return true;
        String extra = settings.get("TRUSTED_ORIGINS");
        if (extra == null) return false;
        for (String o : extra.split(",")) if (origin.equals(o.trim().replaceAll("/+$", ""))) return true;
        return false;
    }

    /** Gives every browser that talks to the API a device cookie (see Client / UsageService). */
    @Bean
    FilterRegistrationBean<OncePerRequestFilter> deviceCookie(Settings settings) {
        OncePerRequestFilter filter = new OncePerRequestFilter() {
            @Override
            protected void doFilterInternal(HttpServletRequest req, HttpServletResponse res, FilterChain chain)
                    throws ServletException, IOException {
                if (req.getRequestURI().startsWith("/api/") && !CALLBACKS.contains(req.getRequestURI())
                        && Client.deviceId(req) == null) {
                    ResponseCookie cookie = ResponseCookie.from(Client.DEVICE_COOKIE, UUID.randomUUID().toString())
                            .path("/").maxAge(Duration.ofDays(730)).httpOnly(true)
                            .secure(settings.secureCookies()).sameSite("Lax").build();
                    res.addHeader("Set-Cookie", cookie.toString());
                }
                chain.doFilter(req, res);
            }
        };
        FilterRegistrationBean<OncePerRequestFilter> bean = new FilterRegistrationBean<>(filter);
        bean.setOrder(Ordered.HIGHEST_PRECEDENCE + 2);
        return bean;
    }
}

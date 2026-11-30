package uz.eduai.web;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

import org.springframework.boot.web.servlet.error.ErrorController;
import org.springframework.core.io.ClassPathResource;
import org.springframework.http.CacheControl;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.stereotype.Controller;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;

import org.springframework.http.HttpHeaders;

import jakarta.servlet.RequestDispatcher;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import uz.eduai.account.AdminAccess;
import uz.eduai.auth.AuthUser;
import uz.eduai.auth.Sessions;

/**
 * Pages without ".html" (/app, /login, /reset?token=...) like Netlify served them,
 * and the branded 404 page for unknown addresses.
 */
@Controller
public class PagesController implements ErrorController {

    private static final Map<String, String> cache = new ConcurrentHashMap<>();

    private final Sessions sessions;
    private final AdminAccess adminAccess;

    public PagesController(Sessions sessions, AdminAccess adminAccess) {
        this.sessions = sessions;
        this.adminAccess = adminAccess;
    }

    /**
     * The admin page itself is served only to the owner (not just its data):
     * signed out -> sign-in page (then back here); anyone else -> the normal 404 page.
     */
    @GetMapping({"/admin", "/admin.html"})
    public ResponseEntity<String> admin(HttpServletRequest req, HttpServletResponse res) {
        AuthUser user = sessions.current(req, res);
        if (user == null) {
            return ResponseEntity.status(302).header(HttpHeaders.LOCATION, "/login?next=/admin")
                    .cacheControl(CacheControl.noStore()).build();
        }
        if (!adminAccess.isAdmin(user)) return notFoundPage();
        return ResponseEntity.ok().contentType(MediaType.TEXT_HTML)
                .cacheControl(CacheControl.noStore().cachePrivate())
                .header("X-Robots-Tag", "noindex")
                .body(load("admin"));
    }

    @GetMapping("/{page:[a-z0-9-]+}")
    public ResponseEntity<String> page(@PathVariable String page) {
        String html = load(page);
        if (html == null) return notFoundPage();
        return ResponseEntity.ok().contentType(MediaType.TEXT_HTML).cacheControl(CacheControl.noCache()).body(html);
    }

    @RequestMapping("/error")
    public ResponseEntity<?> error(HttpServletRequest req) {
        Object code = req.getAttribute(RequestDispatcher.ERROR_STATUS_CODE);
        int status = code instanceof Integer i ? i : 500;
        String path = String.valueOf(req.getAttribute(RequestDispatcher.ERROR_REQUEST_URI));
        if (path.startsWith("/api/")) {
            return ResponseEntity.status(status).contentType(MediaType.APPLICATION_JSON)
                    .body(Map.of("error", status == 404 ? "not_found" : status == 405 ? "method_not_allowed" : "server_error"));
        }
        if (status == 404) return notFoundPage();
        return ResponseEntity.status(status).contentType(MediaType.TEXT_PLAIN).body("Xatolik yuz berdi.");
    }

    public static ResponseEntity<String> notFoundPage() {
        String html = load("404");
        return ResponseEntity.status(404).contentType(html == null ? MediaType.TEXT_PLAIN : MediaType.TEXT_HTML)
                .body(html == null ? "Sahifa topilmadi." : html);
    }

    private static String load(String page) {
        return cache.computeIfAbsent(page, p -> {
            ClassPathResource file = new ClassPathResource("static/" + p + ".html");
            if (!file.exists()) return null;
            try {
                return file.getContentAsString(StandardCharsets.UTF_8);
            } catch (IOException e) {
                return null;
            }
        });
    }
}

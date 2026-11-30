package uz.eduai.web;

import java.io.IOException;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.regex.Pattern;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.web.servlet.FilterRegistrationBean;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.Ordered;
import org.springframework.web.filter.OncePerRequestFilter;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import uz.eduai.core.Db;

/**
 * Counts page views per day and page for the admin panel. Stores no personal data
 * (no IP, no cookie, no user) and skips bots and uptime monitors. Counting happens in the
 * background, so pages never wait for it.
 */
@Configuration
public class PageViews {

    private static final Logger log = LoggerFactory.getLogger(PageViews.class);
    private static final Pattern PAGE = Pattern.compile("^/([a-z0-9-]+)?(\\.html)?$");
    private static final Pattern BOT = Pattern.compile("(?i)bot|crawl|spider|slurp|uptime|monitor|curl|wget|python|java/|headless|preview");

    private final Db db;
    private final ThreadPoolExecutor background = new ThreadPoolExecutor(1, 1, 0, TimeUnit.SECONDS,
            new LinkedBlockingQueue<>(1000), r -> {
                Thread t = new Thread(r, "eduai-pageviews");
                t.setDaemon(true);
                return t;
            }, new ThreadPoolExecutor.DiscardPolicy());

    public PageViews(Db db) {
        this.db = db;
    }

    /** "/" and "/index.html" -> "/", "/features.html" and "/features" -> "/features"; null if not a page. */
    static String pageOf(String uri) {
        var m = PAGE.matcher(uri);
        if (!m.matches()) return null;
        String name = m.group(1);
        return name == null || name.equals("index") ? "/" : "/" + name;
    }

    public void record(String page) {
        background.execute(() -> {
            try {
                db.update("""
                        INSERT INTO page_views (day, path, views) VALUES ((NOW() AT TIME ZONE 'Asia/Tashkent')::date, ?, 1)
                        ON CONFLICT (day, path) DO UPDATE SET views = page_views.views + 1""", page);
            } catch (Exception e) {
                log.warn("page view not counted: {}", e.getMessage());
            }
        });
    }

    @Bean
    FilterRegistrationBean<OncePerRequestFilter> pageViewCounter() {
        OncePerRequestFilter filter = new OncePerRequestFilter() {
            @Override
            protected void doFilterInternal(HttpServletRequest req, HttpServletResponse res, FilterChain chain)
                    throws ServletException, IOException {
                chain.doFilter(req, res);
                if (!"GET".equals(req.getMethod()) || res.getStatus() != 200) return;
                String page = pageOf(req.getRequestURI());
                String agent = req.getHeader("User-Agent");
                if (page == null || agent == null || BOT.matcher(agent).find()) return;
                record(page);
            }
        };
        FilterRegistrationBean<OncePerRequestFilter> bean = new FilterRegistrationBean<>(filter);
        bean.setOrder(Ordered.HIGHEST_PRECEDENCE + 10);
        return bean;
    }
}

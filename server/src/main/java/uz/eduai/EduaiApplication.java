package uz.eduai;

import java.net.URI;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.scheduling.annotation.EnableScheduling;

/** EDUAI: the website (../public) plus its API, in one Spring Boot application. */
@SpringBootApplication
@EnableScheduling
public class EduaiApplication {

    public static void main(String[] args) {
        useDatabaseUrl(System.getenv("DATABASE_URL"));
        SpringApplication.run(EduaiApplication.class, args);
    }

    /**
     * Hosting providers (Neon, Render, Railway...) give a URL like
     * postgres://user:pass@host:5432/db?sslmode=require. JDBC needs it split up.
     */
    static void useDatabaseUrl(String url) {
        if (url == null || url.isBlank() || System.getenv("SPRING_DATASOURCE_URL") != null) return;
        if (!url.startsWith("postgres://") && !url.startsWith("postgresql://")) return;
        URI uri = URI.create(url.replaceFirst("^postgres(ql)?://", "http://"));
        // Neon adds channel_binding=require, which the JDBC driver spells differently: drop it
        // (sslmode=require still forces an encrypted connection).
        String rawQuery = uri.getRawQuery() == null ? "" : uri.getRawQuery().replaceAll("(^|&)channel_binding=[^&]*", "").replaceAll("^&", "");
        String query = rawQuery.isEmpty() ? "" : "?" + rawQuery;
        int port = uri.getPort() == -1 ? 5432 : uri.getPort();
        System.setProperty("spring.datasource.url",
                "jdbc:postgresql://" + uri.getHost() + ":" + port + uri.getRawPath() + query);
        String userInfo = uri.getRawUserInfo();
        if (userInfo != null) {
            String[] parts = userInfo.split(":", 2);
            System.setProperty("spring.datasource.username", URLDecoder.decode(parts[0], StandardCharsets.UTF_8));
            if (parts.length > 1) {
                System.setProperty("spring.datasource.password", URLDecoder.decode(parts[1], StandardCharsets.UTF_8));
            }
        }
    }
}

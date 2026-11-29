package uz.eduai;

import io.zonky.test.db.postgres.embedded.EmbeddedPostgres;

/**
 * Runs the whole site on this computer with no setup:
 *   ./mvnw spring-boot:test-run      (then open http://localhost:8080)
 * Uses a temporary PostgreSQL and a FAKE AI that always gives the same short answers.
 * Set ANTHROPIC_API_KEY before starting to use the real Claude instead.
 * Data is lost when the server stops.
 */
public class DevServer {

    public static void main(String[] args) throws Exception {
        EmbeddedPostgres pg = EmbeddedPostgres.builder().start();
        System.setProperty("spring.datasource.url", pg.getJdbcUrl("postgres", "postgres"));
        System.setProperty("spring.datasource.username", "postgres");
        System.setProperty("spring.datasource.password", "postgres");
        System.setProperty("SITE_URL", "http://localhost:" + System.getProperty("PORT", "8080"));
        System.setProperty("MAIL_TRANSPORT", "json"); // "Parolni unutdim" emails are not really sent
        if (System.getenv("ANTHROPIC_API_KEY") == null) {
            System.setProperty("ANTHROPIC_API_KEY", "fake");
            System.setProperty("ANTHROPIC_BASE_URL", TestSupport.MockApi.url());
            System.out.println("\n*** Fake AI is on: answers are placeholders. Set ANTHROPIC_API_KEY for real answers. ***\n");
        }
        Runtime.getRuntime().addShutdownHook(new Thread(() -> {
            try {
                pg.close();
            } catch (Exception ignored) {
                // shutting down anyway
            }
        }));
        try {
            EduaiApplication.main(args);
        } catch (Throwable e) {
            // e.g. "Port 8080 was already in use": stop completely instead of hanging
            // (the temporary database and the fake AI would otherwise keep running).
            System.err.println("\n*** Server did not start. Is another copy already running? "
                    + "Try a different port: -Dspring-boot.run.jvmArguments=-DPORT=8081 ***\n");
            System.exit(1);
        }
    }
}

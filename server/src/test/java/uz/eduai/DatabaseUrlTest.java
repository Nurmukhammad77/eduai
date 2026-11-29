package uz.eduai;

import static org.junit.jupiter.api.Assertions.assertEquals;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

/** DATABASE_URL in the form hosting providers and deploy/setup.sh use. */
class DatabaseUrlTest {

    @AfterEach
    void clear() {
        System.clearProperty("spring.datasource.url");
        System.clearProperty("spring.datasource.username");
        System.clearProperty("spring.datasource.password");
    }

    @Test
    void vpsStyleUrl() {
        EduaiApplication.useDatabaseUrl("postgres://eduai:3f9a0b7c@localhost:5432/eduai");
        assertEquals("jdbc:postgresql://localhost:5432/eduai", System.getProperty("spring.datasource.url"));
        assertEquals("eduai", System.getProperty("spring.datasource.username"));
        assertEquals("3f9a0b7c", System.getProperty("spring.datasource.password"));
    }

    @Test
    void cloudUrlWithSslAndEncodedPassword() {
        EduaiApplication.useDatabaseUrl("postgresql://user:p%40ss%3Aword@ep-cool.eu-central-1.aws.neon.tech/neondb?sslmode=require");
        assertEquals("jdbc:postgresql://ep-cool.eu-central-1.aws.neon.tech:5432/neondb?sslmode=require",
                System.getProperty("spring.datasource.url"));
        assertEquals("p@ss:word", System.getProperty("spring.datasource.password"));
    }

    @Test
    void neonUrlAsCopiedFromTheDashboard() {
        EduaiApplication.useDatabaseUrl("postgresql://neondb_owner:abc123@ep-quiet-sky-a1b2c3-pooler.eu-central-1.aws.neon.tech/neondb?sslmode=require&channel_binding=require");
        assertEquals("jdbc:postgresql://ep-quiet-sky-a1b2c3-pooler.eu-central-1.aws.neon.tech:5432/neondb?sslmode=require",
                System.getProperty("spring.datasource.url"));
        assertEquals("neondb_owner", System.getProperty("spring.datasource.username"));
    }
}

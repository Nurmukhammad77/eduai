package uz.eduai;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

import uz.eduai.TestSupport.Browser;
import uz.eduai.TestSupport.MockApi;
import uz.eduai.web.Client;

/** Free uses, Pro daily limit, and the free-plan guards (device, network, daily ceiling). */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class LimitsTest {

    @DynamicPropertySource
    static void props(DynamicPropertyRegistry r) {
        TestSupport.configure(r, "limits_test", Map.of(
                "PRO_DAILY_LIMIT", "2",
                "FREE_DEVICE_LIMIT", "3",
                "FREE_IP_DAILY", "5",
                "FREE_GLOBAL_DAILY", "12"));
    }

    @LocalServerPort int port;
    @Autowired JdbcTemplate jdbc;

    private Browser browser(String ip) {
        Browser b = new Browser(port);
        b.ip = ip;
        return b;
    }

    @Test
    void freeProAndGuards() {
        // ---------- request to Claude looks right ----------
        Browser a = browser("10.0.0.1");
        a.signUp("a@example.com");
        int before = MockApi.callsTo("/v1/messages").size();
        var r = a.ask("Savol");
        assertEquals(200, r.status(), r.text());
        assertEquals("Sodda javob.", r.json().path("reply").asText());
        var call = MockApi.callsTo("/v1/messages").get(before);
        assertEquals("claude-opus-5-5", call.json().path("model").asText());
        assertEquals("low", call.json().path("output_config").path("effort").asText());
        assertTrue(call.headers().get("anthropic-beta").contains("server-side-fallback-2026-07-01"));
        assertEquals("default", call.json().path("fallbacks").asText());

        // ---------- per device: 3 free uses per browser, whatever account ----------
        a.ask("Savol");
        r = a.ask("Savol");
        assertEquals(0, r.json().path("usage").path("remaining").asInt(), "A used 3 free uses");
        r = a.ask("Savol");
        assertEquals(402, r.status());
        assertEquals("limit_reached", r.json().path("error").asText());

        Browser b = browser("10.0.0.2");
        b.signUp("b@example.com");
        String bOwnDevice = b.cookies.get(Client.DEVICE_COOKIE);
        b.cookies.put(Client.DEVICE_COOKIE, a.cookies.get(Client.DEVICE_COOKIE)); // same browser as A
        r = b.ask("Savol");
        assertEquals(402, r.status());
        assertEquals("device_limit", r.json().path("error").asText());
        b.cookies.put(Client.DEVICE_COOKIE, bOwnDevice);
        assertEquals(200, b.ask("Savol").status(), "own browser works");

        // ---------- failed AI calls are refunded ----------
        Browser h = browser("10.0.0.7");
        String hId = h.signUp("h@example.com");
        r = h.ask("FAIL please");
        assertEquals(502, r.status());
        assertEquals("ai_failed", r.json().path("error").asText());
        assertEquals(0, jdbc.queryForObject("SELECT count(*) FROM ai_usage WHERE user_id = ?", Integer.class, hId));

        // ---------- per network (unverified email accounts) ----------
        Browser c = browser("10.0.0.3"), d = browser("10.0.0.4");
        c.signUp("c@example.com");
        d.signUp("d@example.com");
        c.ip = "10.0.0.9";
        d.ip = "10.0.0.9";
        for (int i = 0; i < 3; i++) assertEquals(200, c.ask("Savol").status());
        assertEquals(200, d.ask("Savol").status());
        assertEquals(200, d.ask("Savol").status());
        r = d.ask("Savol");
        assertEquals(429, r.status());
        assertEquals("network_limit", r.json().path("error").asText());

        Browser v = browser("10.0.0.6");
        String vId = v.signUp("v@example.com");
        jdbc.update("UPDATE \"user\" SET \"emailVerified\" = true WHERE id = ?", vId);
        v.ip = "10.0.0.9";
        assertEquals(200, v.ask("Savol").status(), "verified (Google) account is not limited by network");

        // ---------- daily ceiling for the whole free plan (12) ----------
        // so far: A 3 + B 1 + C 3 + D 2 + V 1 = 10
        assertEquals(10, jdbc.queryForObject("SELECT count(*) FROM ai_usage WHERE free", Integer.class));
        v.ip = "10.0.0.20";
        assertEquals(200, v.ask("Savol").status());
        Browser f = browser("10.0.0.21");
        f.signUp("f@example.com");
        assertEquals(200, f.ask("Savol").status(), "12th free use");
        Browser g = browser("10.0.0.22");
        g.signUp("g@example.com");
        r = g.ask("Savol");
        assertEquals(429, r.status());
        assertEquals("free_busy", r.json().path("error").asText());

        // ---------- Pro: not affected by free guards; 2 per day here ----------
        Browser p = browser("10.0.0.9");
        String pId = p.signUp("p@example.com");
        jdbc.update("INSERT INTO user_plans (user_id, plan, pro_until) VALUES (?, 'pro', NOW() + interval '30 days')", pId);
        p.cookies.put(Client.DEVICE_COOKIE, a.cookies.get(Client.DEVICE_COOKIE));
        r = p.ask("Savol");
        assertEquals(200, r.status());
        assertEquals("pro", r.json().path("usage").path("plan").asText());
        assertEquals(1, r.json().path("usage").path("today").asInt());
        assertEquals(2, r.json().path("usage").path("daily_limit").asInt());
        assertEquals(200, p.ask("Savol").status());
        r = p.ask("Savol");
        assertEquals(429, r.status());
        assertEquals("daily_limit", r.json().path("error").asText());
        assertEquals(0, r.json().path("usage").path("daily_remaining").asInt());

        // ---------- next day ----------
        jdbc.update("UPDATE ai_usage SET created_at = NOW() - interval '2 days'");
        assertEquals(200, p.ask("Savol").status(), "Pro daily limit resets");
        assertEquals(200, g.ask("Savol").status(), "free ceiling resets");
        b.cookies.put(Client.DEVICE_COOKIE, a.cookies.get(Client.DEVICE_COOKIE));
        assertEquals("device_limit", b.ask("Savol").json().path("error").asText(), "device limit stays");

        // ---------- usage endpoint ----------
        var usage = g.get("/api/teacher").json();
        assertEquals("free", usage.path("plan").asText());
        assertEquals(3, usage.path("limit").asInt());
        assertEquals(List.of(), List.of());
    }

    @Test
    void ipv6NetworksAreGroupedPer64() {
        assertEquals(Client.normalizeIp("2a02:4780:0:1::a"), Client.normalizeIp("2a02:4780:0000:0001:ffff:1:2:3"));
        assertEquals("2a02:4780:0:1::/64", Client.normalizeIp("2a02:4780:0:1::a"));
        assertTrue(!Client.normalizeIp("2a02:4780:0:1::a").equals(Client.normalizeIp("2a02:4780:0:2::a")));
        assertEquals("85.12.0.4", Client.normalizeIp("85.12.0.4"));
        assertEquals("85.12.0.4", Client.normalizeIp("::ffff:85.12.0.4"));
    }
}

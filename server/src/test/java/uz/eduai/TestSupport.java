package uz.eduai;

import java.io.IOException;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.sql.Connection;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.Function;

import org.springframework.test.context.DynamicPropertyRegistry;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.sun.net.httpserver.HttpServer;

import io.zonky.test.db.postgres.embedded.EmbeddedPostgres;

/** Shared test helpers: a real PostgreSQL, a fake outside world, and a cookie-keeping browser. */
public final class TestSupport {

    public static final String SITE = "http://localhost:8888";
    public static final ObjectMapper JSON = new ObjectMapper();

    private static EmbeddedPostgres postgres;

    private TestSupport() {}

    /** A fresh database for one test class, plus the settings every test uses. */
    public static synchronized void configure(DynamicPropertyRegistry registry, String dbName, Map<String, String> extra) {
        try {
            if (postgres == null) postgres = EmbeddedPostgres.builder().start();
            try (Connection c = postgres.getPostgresDatabase().getConnection()) {
                c.createStatement().execute("DROP DATABASE IF EXISTS " + dbName);
                c.createStatement().execute("CREATE DATABASE " + dbName);
            }
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
        String url = postgres.getJdbcUrl("postgres", dbName);
        registry.add("spring.datasource.url", () -> url);
        registry.add("spring.datasource.username", () -> "postgres");
        registry.add("spring.datasource.password", () -> "postgres");
        registry.add("SITE_URL", () -> SITE);
        registry.add("ANTHROPIC_API_KEY", () -> "test-key");
        registry.add("ANTHROPIC_BASE_URL", () -> MockApi.url());
        registry.add("MAIL_TRANSPORT", () -> "json");
        registry.add("MAINTENANCE_ON_START", () -> "0");
        extra.forEach((k, v) -> registry.add(k, () -> v));
    }

    // ------------------------------------------------------------------ fake outside world

    /** One small HTTP server that plays Claude, Uzum and Google in tests. */
    public static final class MockApi {
        public record Call(String path, Map<String, String> headers, String body) {
            public JsonNode json() {
                try {
                    return JSON.readTree(body);
                } catch (Exception e) {
                    return null;
                }
            }
        }

        public record Reply(int status, Object body) {}

        private static HttpServer server;
        public static final List<Call> calls = new CopyOnWriteArrayList<>();
        private static final Map<String, Function<Call, Reply>> handlers = new ConcurrentHashMap<>();

        public static synchronized String url() {
            if (server == null) start();
            return "http://localhost:" + server.getAddress().getPort();
        }

        public static void on(String path, Function<Call, Reply> handler) {
            url();
            handlers.put(path, handler);
        }

        private static void start() {
            try {
                server = HttpServer.create(new InetSocketAddress("localhost", 0), 0);
            } catch (IOException e) {
                throw new IllegalStateException(e);
            }
            handlers.put("/v1/messages", MockApi::claude);
            server.createContext("/", exchange -> {
                String body = new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8);
                Map<String, String> headers = new LinkedHashMap<>();
                exchange.getRequestHeaders().forEach((k, v) -> headers.put(k.toLowerCase(), String.join(",", v)));
                Call call = new Call(exchange.getRequestURI().getPath(), headers, body);
                calls.add(call);
                Function<Call, Reply> h = handlers.get(call.path());
                Reply reply = h == null ? new Reply(404, Map.of("error", "no mock")) : h.apply(call);
                byte[] out = JSON.writeValueAsBytes(reply.body());
                exchange.getResponseHeaders().add("Content-Type", "application/json");
                exchange.sendResponseHeaders(reply.status(), out.length);
                try (OutputStream os = exchange.getResponseBody()) {
                    os.write(out);
                }
            });
            server.start();
        }

        /** Fake Claude: structured answers by schema, "FAIL" in the question = server error. */
        static Reply claude(Call call) {
            JsonNode req = call.json();
            String lastMessage = req.path("messages").get(req.path("messages").size() - 1).path("content").toString();
            if (lastMessage.contains("FAIL")) {
                return new Reply(500, Map.of("type", "error", "error", Map.of("type", "api_error", "message", "boom")));
            }
            JsonNode schema = req.path("output_config").path("format").path("schema").path("properties");
            String text;
            if (schema.has("key_points")) {
                text = "{\"title\":\"Fotosintez\",\"summary\":\"Qisqa.\",\"key_points\":[\"A\",\"B\"],"
                        + "\"terms\":[{\"term\":\"Xlorofill\",\"definition\":\"Yashil modda\"}],\"conclusion\":\"Xulosa.\"}";
            } else if (schema.has("questions")) {
                text = "{\"title\":\"Kasrlar\",\"questions\":["
                        + "{\"question\":\"1/2 = ?\",\"options\":[\"0,5\",\"2\",\"1\",\"0,2\"],\"answer_index\":0,\"explanation\":\"Yarim.\"},"
                        + "{\"question\":\"Xato\",\"options\":[\"a\",\"b\"],\"answer_index\":0,\"explanation\":\"3 ta variant yo'q.\"}]}";
            } else if (schema.has("cards")) {
                text = "{\"title\":\"So'zlar\",\"cards\":[{\"front\":\"apple\",\"back\":\"olma\"},{\"front\":\"book\",\"back\":\"kitob\"},{\"front\":\" \",\"back\":\"\"}]}";
            } else {
                text = "Sodda javob.";
            }
            Map<String, Object> message = new LinkedHashMap<>();
            message.put("id", "msg_" + UUID.randomUUID());
            message.put("type", "message");
            message.put("role", "assistant");
            message.put("model", req.path("model").asText());
            message.put("content", List.of(Map.of("type", "text", "text", text)));
            message.put("stop_reason", "end_turn");
            message.put("stop_sequence", null);
            message.put("usage", Map.of("input_tokens", 10, "output_tokens", 10));
            return new Reply(200, message);
        }

        public static List<Call> callsTo(String path) {
            return calls.stream().filter(c -> c.path().equals(path)).toList();
        }
    }

    // ------------------------------------------------------------------ browser

    /** A browser with its own cookies, talking to the test server. */
    public static final class Browser {
        public record Res(int status, JsonNode json, String text, HttpResponse<String> raw) {
            public String header(String name) {
                return raw.headers().firstValue(name).orElse(null);
            }

            public List<String> setCookies() {
                return raw.headers().allValues("set-cookie");
            }
        }

        private static final HttpClient HTTP = HttpClient.newBuilder().followRedirects(HttpClient.Redirect.NEVER).build();
        private final String base;
        public final Map<String, String> cookies = new LinkedHashMap<>();
        public String ip = "10.9.9.9";
        public String origin = SITE;

        public Browser(int port) {
            this.base = "http://localhost:" + port;
        }

        public Res get(String path) {
            return send(builder(path).GET());
        }

        public Res delete(String path) {
            return send(builder(path).DELETE());
        }

        public Res post(String path, Object json) {
            try {
                return send(builder(path).header("Content-Type", "application/json")
                        .POST(HttpRequest.BodyPublishers.ofString(json instanceof String s ? s : JSON.writeValueAsString(json))));
            } catch (Exception e) {
                throw new IllegalStateException(e);
            }
        }

        public Res postForm(String path, Map<String, String> form) {
            StringBuilder sb = new StringBuilder();
            form.forEach((k, v) -> {
                if (sb.length() > 0) sb.append('&');
                sb.append(java.net.URLEncoder.encode(k, StandardCharsets.UTF_8)).append('=')
                        .append(java.net.URLEncoder.encode(v, StandardCharsets.UTF_8));
            });
            return send(builder(path).header("Content-Type", "application/x-www-form-urlencoded")
                    .POST(HttpRequest.BodyPublishers.ofString(sb.toString())));
        }

        public Res postFile(String path, String filename, String type, byte[] data) {
            String boundary = "----eduai" + UUID.randomUUID();
            List<byte[]> parts = new ArrayList<>();
            parts.add(("--" + boundary + "\r\nContent-Disposition: form-data; name=\"file\"; filename=\"" + filename
                    + "\"\r\nContent-Type: " + type + "\r\n\r\n").getBytes(StandardCharsets.UTF_8));
            parts.add(data);
            parts.add(("\r\n--" + boundary + "--\r\n").getBytes(StandardCharsets.UTF_8));
            return send(builder(path).header("Content-Type", "multipart/form-data; boundary=" + boundary)
                    .POST(HttpRequest.BodyPublishers.ofByteArrays(parts)));
        }

        public HttpRequest.Builder builder(String path) {
            HttpRequest.Builder b = HttpRequest.newBuilder(URI.create(base + path)).header("X-Forwarded-For", ip);
            if (origin != null) b.header("Origin", origin);
            if (!cookies.isEmpty()) {
                StringBuilder c = new StringBuilder();
                cookies.forEach((k, v) -> c.append(c.length() == 0 ? "" : "; ").append(k).append('=').append(v));
                b.header("Cookie", c.toString());
            }
            return b;
        }

        public Res send(HttpRequest.Builder b) {
            try {
                HttpResponse<String> r = HTTP.send(b.build(), HttpResponse.BodyHandlers.ofString());
                for (String sc : r.headers().allValues("set-cookie")) {
                    String pair = sc.split(";", 2)[0];
                    int eq = pair.indexOf('=');
                    String name = pair.substring(0, eq).trim(), value = pair.substring(eq + 1).trim();
                    if (value.isEmpty() || sc.toLowerCase().contains("max-age=0")) cookies.remove(name);
                    else cookies.put(name, value);
                }
                JsonNode json = null;
                try {
                    json = r.body().isEmpty() ? null : JSON.readTree(r.body());
                } catch (Exception ignored) {
                    // not JSON (a page)
                }
                return new Res(r.statusCode(), json, r.body(), r);
            } catch (Exception e) {
                throw new IllegalStateException(e);
            }
        }

        /** Signs up a new account from this browser; returns the user id. */
        public String signUp(String email) {
            Res r = post("/api/auth/sign-up/email", Map.of("name", "Test User", "email", email, "password", "password123"));
            if (r.status() != 200) throw new IllegalStateException("sign-up failed: " + r.status() + " " + r.text());
            return r.json().path("user").path("id").asText();
        }

        public Res ask(String question) {
            return post("/api/teacher", Map.of("messages", List.of(Map.of("role", "user", "content", question))));
        }
    }
}

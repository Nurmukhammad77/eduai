package uz.eduai.ai;

import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import com.anthropic.client.AnthropicClient;
import com.anthropic.client.okhttp.AnthropicOkHttpClient;
import com.anthropic.core.JsonValue;
import com.anthropic.errors.AnthropicServiceException;
import com.anthropic.errors.BadRequestException;
import com.anthropic.errors.RateLimitException;
import com.anthropic.models.messages.JsonOutputFormat;
import com.anthropic.models.messages.Message;
import com.anthropic.models.messages.MessageCreateParams;
import com.anthropic.models.messages.OutputConfig;
import com.anthropic.models.messages.StopReason;
import com.anthropic.models.messages.TextBlock;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

import jakarta.servlet.http.HttpServletRequest;
import uz.eduai.auth.AuthUser;
import uz.eduai.core.ApiException;
import uz.eduai.core.Settings;
import uz.eduai.web.Client;

/**
 * Claude calls for the AI features: reserve a use -> call the model -> give the use
 * back if anything went wrong, so failures never cost the student.
 */
@Service
public class AiService {

    private static final Logger log = LoggerFactory.getLogger(AiService.class);

    public record Outcome<T>(T result, Map<String, Object> usage) {}

    private final Settings settings;
    private final UsageService usage;
    private final ObjectMapper json;
    private volatile AnthropicClient client;

    public AiService(Settings settings, UsageService usage, ObjectMapper json) {
        this.settings = settings;
        this.usage = usage;
        this.json = json;
    }

    private AnthropicClient client() {
        if (client == null) {
            synchronized (this) {
                if (client == null) {
                    AnthropicOkHttpClient.Builder b = AnthropicOkHttpClient.builder()
                            .apiKey(settings.get("ANTHROPIC_API_KEY"))
                            // one attempt with a 50 s timeout: an answer or a clear error within a minute
                            .timeout(Duration.ofSeconds(50))
                            .maxRetries(0);
                    String base = settings.get("ANTHROPIC_BASE_URL");
                    if (base != null) b.baseUrl(base);
                    client = b.build();
                }
            }
        }
        return client;
    }

    /** Models that accept the server-side refusal fallback ("fallbacks": "default"). */
    private static final java.util.Set<String> FALLBACK_MODELS = java.util.Set.of(
            "claude-fable-5-2", "claude-fable-5-1", "claude-opus-5-5", "claude-opus-5", "claude-sonnet-5-5");

    /**
     * The model for one tool: AI_MODEL_TEACHER / _PDF / _QUIZ / _CARDS, else AI_MODEL
     * (default claude-opus-5-5). Lets cheap tools run on claude-haiku-5-5 while others stay larger.
     */
    public String modelFor(String feature) {
        return settings.get("AI_MODEL_" + feature.toUpperCase(java.util.Locale.ROOT), settings.aiModel());
    }

    /** A request with the tool's model, effort "low" and (optionally) a JSON answer format. */
    public MessageCreateParams.Builder request(String feature, String system, Map<String, Object> jsonSchema) {
        OutputConfig.Builder output = OutputConfig.builder().effort(OutputConfig.Effort.LOW);
        if (jsonSchema != null) {
            JsonOutputFormat.Schema.Builder schema = JsonOutputFormat.Schema.builder();
            jsonSchema.forEach((k, v) -> schema.putAdditionalProperty(k, JsonValue.from(v)));
            output.format(JsonOutputFormat.builder().schema(schema.build()).build());
        }
        String model = modelFor(feature);
        MessageCreateParams.Builder b = MessageCreateParams.builder()
                .model(model)
                .maxTokens(16000L)
                .system(system)
                .outputConfig(output.build());
        if (FALLBACK_MODELS.contains(model) && !"0".equals(settings.get("AI_REFUSAL_FALLBACK"))) {
            // If Claude declines a request, the API retries it on a fallback model
            // instead of returning a refusal (server-side fallback, beta).
            b.putAdditionalHeader("anthropic-beta", "server-side-fallback-2026-07-01");
            b.putAdditionalBodyProperty("fallbacks", JsonValue.from("default"));
        }
        return b;
    }

    /** Plain text of the answer. */
    public static String text(Message message) {
        return message.content().stream()
                .flatMap(block -> block.text().stream())
                .map(TextBlock::text)
                .collect(Collectors.joining("\n"))
                .trim();
    }

    /** The answer parsed as JSON (for requests with a JSON schema), or null. */
    public JsonNode jsonAnswer(Message message) {
        try {
            String text = text(message);
            return text.isEmpty() ? null : json.readTree(text);
        } catch (Exception e) {
            return null;
        }
    }

    /**
     * Runs one AI request for a feature, counting it against the user's limits.
     * `shape` turns Claude's answer into what the feature returns (null = unusable).
     */
    public <T> Outcome<T> run(AuthUser user, String feature, HttpServletRequest req,
                              MessageCreateParams params, Function<Message, T> shape) {
        if (!settings.aiConfigured()) throw ApiException.error(503, "ai_not_configured");

        UsageService.Reservation r = usage.reserve(user.id(), feature, Client.deviceId(req), Client.ip(req));
        if (!r.allowed()) {
            int status = List.of("daily_limit", "network_limit", "free_busy").contains(r.reason()) ? 429 : 402;
            throw ApiException.withUsage(status, r.reason(), r.usage());
        }

        Message message;
        try {
            message = client().messages().create(params);
        } catch (RateLimitException e) {
            usage.refund(r.id());
            log.error("[{}] AI rate limited: {}", feature, e.getMessage());
            throw ApiException.error(429, "busy");
        } catch (BadRequestException e) {
            usage.refund(r.id());
            log.error("[{}] AI bad request: {}", feature, e.getMessage());
            throw ApiException.error(400, "ai_bad_request");
        } catch (AnthropicServiceException e) {
            usage.refund(r.id());
            log.error("[{}] AI API error {}: {}", feature, e.statusCode(), e.getMessage());
            throw ApiException.error(502, "ai_failed");
        } catch (RuntimeException e) {
            usage.refund(r.id());
            log.error("[{}] AI request failed", feature, e);
            throw ApiException.error(502, "ai_failed");
        }

        StopReason stop = message.stopReason().orElse(null);
        if (StopReason.REFUSAL.equals(stop)) {
            usage.refund(r.id());
            throw ApiException.withUsage(422, "refused", usage.read(user.id()));
        }
        T result = StopReason.MAX_TOKENS.equals(stop) ? null : shape.apply(message);
        if (result == null) {
            usage.refund(r.id());
            throw ApiException.withUsage(502, "incomplete", usage.read(user.id()));
        }
        return new Outcome<>(result, r.usage());
    }

    // ---------- small JSON-schema builders for structured answers ----------

    public static Map<String, Object> object(Map<String, Object> properties) {
        return Map.of("type", "object", "properties", properties,
                "required", List.copyOf(properties.keySet()), "additionalProperties", false);
    }

    public static Map<String, Object> string() {
        return Map.of("type", "string");
    }

    public static Map<String, Object> integer() {
        return Map.of("type", "integer");
    }

    public static Map<String, Object> array(Map<String, Object> items) {
        return Map.of("type", "array", "items", items);
    }

    /** The study material sent by the student: a short topic or a pasted text. */
    public static String source(Map<String, Object> body) {
        String topic = body.get("topic") instanceof String s ? s.trim() : "";
        String material = body.get("material") instanceof String s ? s.trim() : "";
        if (!material.isEmpty()) {
            if (material.length() > 30_000) throw ApiException.error(400, "too_long");
            return "Study material:\n<material>\n" + material + "\n</material>";
        }
        if (!topic.isEmpty() && topic.length() <= 200) return "Topic: " + topic;
        throw ApiException.error(400, "missing_source");
    }
}

package uz.eduai.core;

import java.util.LinkedHashMap;
import java.util.Map;

/** Ends a request with a JSON error, e.g. {"error": "limit_reached", "usage": {...}}. */
public class ApiException extends RuntimeException {

    public final int status;
    public final Map<String, Object> body;

    public ApiException(int status, Map<String, Object> body) {
        super(String.valueOf(body.getOrDefault("error", body.get("code"))));
        this.status = status;
        this.body = body;
    }

    /** {"error": code} */
    public static ApiException error(int status, String code) {
        return new ApiException(status, Map.of("error", code));
    }

    /** {"error": code, "usage": usage} */
    public static ApiException withUsage(int status, String code, Object usage) {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("error", code);
        body.put("usage", usage);
        return new ApiException(status, body);
    }

    /** Auth-style error: {"code": CODE, "message": text} (what the login pages read). */
    public static ApiException code(int status, String code, String message) {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("code", code);
        body.put("message", message);
        return new ApiException(status, body);
    }
}

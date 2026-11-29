package uz.eduai.auth;

import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.Map;

/** The signed-in user. Add a parameter of this type to a controller method to require sign-in. */
public record AuthUser(String id, String name, String email, boolean emailVerified, String image,
                       Instant createdAt, Instant updatedAt, String sessionId) {

    /** The user object in the shape the pages expect (Better Auth's field names). */
    public Map<String, Object> toJson() {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("id", id);
        m.put("name", name);
        m.put("email", email);
        m.put("emailVerified", emailVerified);
        m.put("image", image);
        m.put("createdAt", createdAt);
        m.put("updatedAt", updatedAt);
        return m;
    }

    static AuthUser from(Map<String, Object> row, String sessionId) {
        return new AuthUser(
                (String) row.get("id"),
                (String) row.get("name"),
                (String) row.get("email"),
                Boolean.TRUE.equals(row.get("emailVerified")),
                (String) row.get("image"),
                (Instant) row.get("createdAt"),
                (Instant) row.get("updatedAt"),
                sessionId);
    }
}

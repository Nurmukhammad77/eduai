package uz.eduai.account;

import java.util.Map;

import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import uz.eduai.auth.AuthUser;
import uz.eduai.auth.PasswordHasher;
import uz.eduai.auth.RateLimiter;
import uz.eduai.auth.Sessions;
import uz.eduai.core.ApiException;
import uz.eduai.core.Db;

/**
 * POST /api/account/delete  { email, password? } — the student deletes their own account.
 * They must type their email; accounts with a password must also give the password.
 * Removed: profile, sessions, sign-in methods, archive, files, tests, cards, plan.
 * Kept without the person: payment records (accounting) and AI-use counts per device
 * (so deleting and re-registering does not give new free uses). The network address is erased.
 */
@RestController
public class AccountController {

    private final Db db;
    private final Sessions sessions;
    private final RateLimiter limits;

    public AccountController(Db db, Sessions sessions, RateLimiter limits) {
        this.db = db;
        this.sessions = sessions;
        this.limits = limits;
    }

    @PostMapping("/api/account/delete")
    public Map<String, Object> delete(AuthUser user, @RequestBody Map<String, Object> body,
                                      HttpServletRequest req, HttpServletResponse res) {
        limits.check("account-delete:" + user.id(), 900, 5);
        String email = body.get("email") instanceof String s ? s.trim().toLowerCase() : "";
        if (!email.equals(user.email())) throw ApiException.code(400, "EMAIL_MISMATCH", "Type your email to confirm");

        Map<String, Object> credential = db.row(
                "SELECT \"password\" FROM \"account\" WHERE \"userId\" = ? AND \"providerId\" = 'credential'", user.id());
        if (credential != null) {
            String password = body.get("password") instanceof String s ? s : "";
            if (!PasswordHasher.verify((String) credential.get("password"), password)) {
                throw ApiException.code(400, "INVALID_PASSWORD", "Invalid password");
            }
        }

        db.inTransaction(() -> {
            db.update("UPDATE ai_usage SET ip = NULL WHERE user_id = ?", user.id());
            // everything else that belongs to the user goes with it (ON DELETE CASCADE / SET NULL)
            db.update("DELETE FROM \"user\" WHERE \"id\" = ?", user.id());
            return null;
        });
        sessions.end(req, res);
        return Map.of("ok", true);
    }
}

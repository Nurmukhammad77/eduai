package uz.eduai.account;

import java.util.Arrays;

import org.springframework.stereotype.Component;

import uz.eduai.auth.AuthUser;
import uz.eduai.core.Settings;

/**
 * Who is the site owner: an email listed in ADMIN_EMAILS whose address is verified
 * (signed in with Google). A password account alone is not enough, because anyone could
 * register the owner's address with a password before the owner does.
 */
@Component
public class AdminAccess {

    private final Settings settings;

    public AdminAccess(Settings settings) {
        this.settings = settings;
    }

    public boolean isAdmin(AuthUser user) {
        if (user == null || !user.emailVerified()) return false;
        String list = settings.get("ADMIN_EMAILS");
        return list != null && Arrays.stream(list.split(","))
                .map(e -> e.trim().toLowerCase())
                .anyMatch(e -> !e.isEmpty() && e.equals(user.email()));
    }
}

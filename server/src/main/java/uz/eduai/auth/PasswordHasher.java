package uz.eduai.auth;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.text.Normalizer;
import java.util.HexFormat;

import org.bouncycastle.crypto.generators.SCrypt;

import uz.eduai.core.Ids;

/**
 * scrypt password hashes in exactly the format the old Better Auth server wrote
 * ("saltHex:keyHex", N=16384, r=16, p=1, 64-byte key, password in NFKC form),
 * so everyone who signed up on the Netlify version keeps their password.
 */
public final class PasswordHasher {

    private static final int N = 16384, R = 16, P = 1, KEY_LENGTH = 64;
    private static final HexFormat HEX = HexFormat.of();

    private PasswordHasher() {}

    public static String hash(String password) {
        String salt = HEX.formatHex(Ids.randomBytes(16));
        return salt + ":" + HEX.formatHex(key(password, salt));
    }

    public static boolean verify(String stored, String password) {
        if (stored == null || password == null) return false;
        String[] parts = stored.split(":");
        if (parts.length != 2 || parts[0].isEmpty() || parts[1].isEmpty()) return false;
        byte[] expected;
        try {
            expected = HEX.parseHex(parts[1]);
        } catch (IllegalArgumentException e) {
            return false;
        }
        return MessageDigest.isEqual(key(password, parts[0]), expected);
    }

    private static byte[] key(String password, String salt) {
        byte[] pw = Normalizer.normalize(password, Normalizer.Form.NFKC).getBytes(StandardCharsets.UTF_8);
        // Better Auth passes the salt as its hex *text*, not as decoded bytes.
        return SCrypt.generate(pw, salt.getBytes(StandardCharsets.UTF_8), N, R, P, KEY_LENGTH);
    }
}

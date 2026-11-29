package uz.eduai.web;

import jakarta.servlet.http.Cookie;
import jakarta.servlet.http.HttpServletRequest;

/**
 * Who is calling: the long-lived device cookie and the visitor's network address.
 * Used to stop one person from collecting free uses with many accounts.
 */
public final class Client {

    public static final String DEVICE_COOKIE = "eduai_did";

    private Client() {}

    public static String cookie(HttpServletRequest req, String name) {
        Cookie[] cookies = req.getCookies();
        if (cookies == null) return null;
        for (Cookie c : cookies) if (name.equals(c.getName())) return c.getValue();
        return null;
    }

    /** The device cookie, or null when the browser does not have a valid one yet. */
    public static String deviceId(HttpServletRequest req) {
        String id = cookie(req, DEVICE_COOKIE);
        return id != null && id.matches("[A-Za-z0-9-]{20,64}") ? id : null;
    }

    /**
     * The visitor's address. Behind a proxy, Tomcat has already replaced it with the
     * X-Forwarded-For value (only when the proxy is on an internal address).
     * IPv6 users often get a whole /64 block, so the block counts as one network.
     */
    public static String ip(HttpServletRequest req) {
        // Some hosts put the visitor's address in their own header (e.g. CF-Connecting-IP behind
        // Cloudflare). Set CLIENT_IP_HEADER only when the host guarantees that header.
        String header = System.getenv("CLIENT_IP_HEADER");
        if (header != null && !header.isBlank()) {
            String value = req.getHeader(header.trim());
            if (value != null && !value.isBlank()) return normalizeIp(value.split(",")[0]);
        }
        return normalizeIp(req.getRemoteAddr());
    }

    public static String normalizeIp(String raw) {
        if (raw == null || raw.isBlank()) return null;
        String ip = raw.trim().toLowerCase();
        if (ip.startsWith("::ffff:")) return ip.substring(7);
        if (!ip.contains(":")) return ip;
        int zone = ip.indexOf('%');
        if (zone >= 0) ip = ip.substring(0, zone);
        String[] groups = expandIpv6(ip);
        StringBuilder out = new StringBuilder();
        for (int i = 0; i < 4; i++) {
            if (i > 0) out.append(':');
            out.append(groups[i].replaceFirst("^0+(?=.)", ""));
        }
        return out.append("::/64").toString();
    }

    private static String[] expandIpv6(String ip) {
        String[] halves = ip.split("::", -1);
        String[] head = halves[0].isEmpty() ? new String[0] : halves[0].split(":");
        String[] tail = halves.length < 2 || halves[1].isEmpty() ? new String[0] : halves[1].split(":");
        String[] out = new String[8];
        java.util.Arrays.fill(out, "0");
        for (int i = 0; i < head.length && i < 8; i++) out[i] = head[i];
        for (int i = 0; i < tail.length && i < 8; i++) out[8 - tail.length + i] = tail[i];
        return out;
    }
}

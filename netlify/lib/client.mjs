// Who is calling: a long-lived device cookie and the visitor's network address.
// Used to stop one person from collecting free uses with many accounts.
import { randomUUID } from "node:crypto";

export const DEVICE_COOKIE = "eduai_did";
const TWO_YEARS = 60 * 60 * 24 * 365 * 2;

export function deviceId(req) {
  const cookies = req.headers.get("cookie") || "";
  const match = cookies.match(/(?:^|;\s*)eduai_did=([A-Za-z0-9-]{20,64})(?:;|$)/);
  return match ? match[1] : null;
}

export function deviceCookie(id = randomUUID()) {
  return `${DEVICE_COOKIE}=${id}; Path=/; Max-Age=${TWO_YEARS}; HttpOnly; Secure; SameSite=Lax`;
}

// Adds the device cookie to a response when the browser does not have one yet.
export function withDeviceCookie(req, res) {
  if (deviceId(req)) return res;
  const out = new Response(res.body, res);
  out.headers.append("Set-Cookie", deviceCookie());
  return out;
}

// IPv6 users often get a whole /64 block, so the block counts as one network.
function expandIpv6(ip) {
  const [head, tail = ""] = ip.split("::");
  const a = head ? head.split(":") : [];
  const b = tail ? tail.split(":") : [];
  const fill = ip.includes("::") ? Array(Math.max(0, 8 - a.length - b.length)).fill("0") : [];
  return [...a, ...fill, ...b];
}

export function clientIp(req) {
  // Netlify sets this header itself; visitors cannot override it.
  const raw = (req.headers.get("x-nf-client-connection-ip") || req.headers.get("x-forwarded-for") || "")
    .split(",")[0]
    .trim()
    .toLowerCase();
  if (!raw) return null;
  if (raw.includes(":") && !raw.startsWith("::ffff:")) {
    return expandIpv6(raw).slice(0, 4).map((part) => part.replace(/^0+(?=.)/, "")).join(":") + "::/64";
  }
  return raw.replace(/^::ffff:/, "");
}

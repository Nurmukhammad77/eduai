// /api/config  GET -> which sign-in options are switched on (public, no secrets)
import { googleEnabled } from "../lib/auth.mjs";
import { mailEnabled } from "../lib/mail.mjs";

export default () =>
  Response.json(
    { google: googleEnabled, passwordReset: mailEnabled },
    { headers: { "Cache-Control": "no-store" } },
  );

export const config = { path: "/api/config" };

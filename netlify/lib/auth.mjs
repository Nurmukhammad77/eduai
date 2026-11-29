// Shared Better Auth setup, used by the auth and AI Teacher functions.
import { createHash } from "node:crypto";
import { betterAuth } from "better-auth";
import { getDatabase, getConnectionString } from "@netlify/database";
import { mailEnabled, resetPasswordEmail, sendMail } from "./mail.mjs";

export const db = getDatabase();

// Session cookies are signed with BETTER_AUTH_SECRET when it is set in Netlify.
// Until then, a secret is derived from the database URL, which is itself a
// server-only secret, so nothing sensitive has to be stored in the code.
const secret =
  process.env.BETTER_AUTH_SECRET ||
  createHash("sha256")
    .update(`eduai-better-auth:${process.env.NETLIFY_DB_URL || getConnectionString()}`)
    .digest("hex");

const siteUrl = process.env.URL || "http://localhost:8888";

// "Sign in with Google" turns on once GOOGLE_CLIENT_ID and GOOGLE_CLIENT_SECRET
// are set in Netlify (Project configuration -> Environment variables).
export const googleEnabled = Boolean(process.env.GOOGLE_CLIENT_ID && process.env.GOOGLE_CLIENT_SECRET);

export const auth = betterAuth({
  appName: "EDUAI",
  database: db.pool,
  secret,
  baseURL: siteUrl,
  basePath: "/api/auth",
  trustedOrigins: [siteUrl, process.env.DEPLOY_PRIME_URL, process.env.DEPLOY_URL].filter(Boolean),
  emailAndPassword: {
    enabled: true,
    autoSignIn: true,
    minPasswordLength: 8,
    maxPasswordLength: 128,
    // "Parolni unutdim": works once SMTP_USER / SMTP_PASS are set (see lib/mail.mjs).
    resetPasswordTokenExpiresIn: 60 * 60, // 1 hour
    ...(mailEnabled
      ? {
          sendResetPassword: async ({ user, url }) => {
            const mail = resetPasswordEmail(user.name, url);
            await sendMail({ to: user.email, ...mail });
          },
        }
      : {}),
  },
  socialProviders: googleEnabled
    ? {
        google: {
          clientId: process.env.GOOGLE_CLIENT_ID,
          clientSecret: process.env.GOOGLE_CLIENT_SECRET,
          prompt: "select_account",
        },
      }
    : {},
  account: {
    // Google verifies email addresses, so a Google sign-in with the same email
    // joins the existing email+password account instead of creating a second one.
    accountLinking: { enabled: true, trustedProviders: ["google"] },
  },
  session: {
    expiresIn: 60 * 60 * 24 * 30, // 30 days
  },
  rateLimit: {
    enabled: true,
    // Counters live in Postgres ("rateLimit" table): in-memory counters would
    // reset with every new serverless instance and barely limit anything.
    storage: "database",
    customRules: {
      // New email accounts: at most 5 per network per hour.
      "/sign-up/email": { window: 60 * 60, max: 5 },
      "/request-password-reset": { window: 60 * 15, max: 3 },
    },
  },
  advanced: {
    // Netlify passes the visitor's real IP in this header, so rate limits
    // count each visitor separately instead of everyone together.
    ipAddress: { ipAddressHeaders: ["x-nf-client-connection-ip", "x-forwarded-for"] },
  },
});

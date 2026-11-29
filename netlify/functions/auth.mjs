// /api/auth/* — sign up, sign in, sign out and session (Better Auth).
import { auth } from "../lib/auth.mjs";
import { withDeviceCookie } from "../lib/client.mjs";

// Every auth response also gives the browser its device cookie (if missing),
// which the free-plan guards use (see lib/usage.mjs).
export default async (req) => withDeviceCookie(req, await auth.handler(req));

export const config = { path: "/api/auth/*" };

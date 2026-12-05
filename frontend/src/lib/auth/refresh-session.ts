import type { NextResponse } from "next/server";
import { refresh, type Tokens } from "@/lib/shared/api";
import {
  ACCESS_COOKIE,
  REFRESH_COOKIE,
  accessCookieOptions,
  refreshCookieOptions,
} from "@/lib/auth/session-cookies";

const SHARE_MS = 10_000;
const inFlight = new Map<string, Promise<Tokens>>();

export function refreshOnce(
  token: string,
  clientHeaders: Record<string, string>,
): Promise<Tokens> {
  let call = inFlight.get(token);
  if (!call) {
    call = refresh(token, clientHeaders);
    inFlight.set(token, call);
    const forget = () => setTimeout(() => inFlight.delete(token), SHARE_MS);
    call.then(forget, () => inFlight.delete(token));
  }
  return call;
}

const EXPIRY_MARGIN_MS = 5_000;

export function isExpiringSoon(accessToken: string, now = Date.now()): boolean {
  try {
    const payload = accessToken
      .split(".")[1]
      .replace(/-/g, "+")
      .replace(/_/g, "/");
    const { exp } = JSON.parse(atob(payload)) as { exp?: unknown };
    return typeof exp === "number" && exp * 1000 - now < EXPIRY_MARGIN_MS;
  } catch {
    return false;
  }
}

export function setSessionCookiesOn(response: NextResponse, tokens: Tokens) {
  const secure = process.env.NODE_ENV === "production";
  response.cookies.set(
    ACCESS_COOKIE,
    tokens.accessToken,
    accessCookieOptions(tokens.expiresIn, secure),
  );
  response.cookies.set(
    REFRESH_COOKIE,
    tokens.refreshToken,
    refreshCookieOptions(secure),
  );
}

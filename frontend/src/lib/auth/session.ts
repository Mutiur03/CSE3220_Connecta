import "server-only";

import { cookies, headers } from "next/headers";
import { cache } from "react";
import { redirect } from "next/navigation";
import { ApiError, fetchMe, type Tokens, type User } from "../shared/api";
import {
  ACCESS_COOKIE,
  REFRESH_COOKIE,
  accessCookieOptions,
  refreshCookieOptions,
  REQUESTED_PATH_HEADER,
} from "./session-cookies";

const secure = () => process.env.NODE_ENV === "production";

export async function setSessionCookies(tokens: Tokens) {
  const store = await cookies();
  store.set(
    ACCESS_COOKIE,
    tokens.accessToken,
    accessCookieOptions(tokens.expiresIn, secure()),
  );
  store.set(
    REFRESH_COOKIE,
    tokens.refreshToken,
    refreshCookieOptions(secure()),
  );
}

export async function clearSessionCookies() {
  const store = await cookies();
  store.delete(ACCESS_COOKIE);
  store.delete(REFRESH_COOKIE);
}

export async function getRefreshToken() {
  return (await cookies()).get(REFRESH_COOKIE)?.value;
}

export const fetchMeOnce = cache(fetchMe);

export async function getCurrentUser(next?: string): Promise<User> {
  next ??= await requestedPath();
  const store = await cookies();
  const accessToken = store.get(ACCESS_COOKIE)?.value;
  const hasRefresh = store.has(REFRESH_COOKIE);

  if (accessToken) {
    try {
      return await fetchMeOnce(accessToken);
    } catch (error) {
      if (!(error instanceof ApiError && error.status === 401)) throw error;
    }
  }
  redirect(hasRefresh ? refreshPath(next) : "/login");
}

export async function redirectOnUnauthorized(error: unknown): Promise<never> {
  if (!(error instanceof ApiError && error.status === 401)) throw error;
  const next = await requestedPath();
  const hasRefresh = (await cookies()).has(REFRESH_COOKIE);
  redirect(hasRefresh ? refreshPath(next) : "/login");
}

async function requestedPath() {
  return (await headers()).get(REQUESTED_PATH_HEADER) ?? "/";
}

function refreshPath(next: string) {
  return `/session/refresh?next=${encodeURIComponent(next)}`;
}

export async function getAccessToken(next?: string): Promise<string> {
  next ??= await requestedPath();
  const store = await cookies();
  const accessToken = store.get(ACCESS_COOKIE)?.value;
  if (accessToken) return accessToken;
  redirect(store.has(REFRESH_COOKIE) ? refreshPath(next) : "/login");
}

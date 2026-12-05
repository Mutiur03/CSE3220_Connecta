import { NextRequest, NextResponse } from "next/server";
import { ApiError, type Tokens } from "@/lib/shared/api";
import { backendIsUp } from "@/lib/shared/backend-health";
import { clientHeadersFrom } from "@/lib/shared/client-headers";
import {
  isExpiringSoon,
  refreshOnce,
  setSessionCookiesOn,
} from "@/lib/auth/refresh-session";
import {
  AUTH_PATHS,
  signedInLoginTarget,
  UNAVAILABLE_REASON,
} from "@/lib/shared/redirect";
import {
  ACCESS_COOKIE,
  REFRESH_COOKIE,
  REQUESTED_PATH_HEADER,
} from "@/lib/auth/session-cookies";

const PUBLIC_PATHS = new Set(["/invitations/accept"]);

const REJECTED = "rejected";

export async function proxy(request: NextRequest) {
  const { pathname, searchParams } = request.nextUrl;
  const signedIn =
    request.cookies.has(ACCESS_COOKIE) || request.cookies.has(REFRESH_COOKIE);
  const onAuthPage = AUTH_PATHS.has(pathname);
  const flagged = searchParams.get("reason") === UNAVAILABLE_REASON;
  const backendDown = flagged && !(await backendIsUp());
  if (flagged && !backendDown && !signedIn && pathname === "/login") {
    const login = new URL("/login", request.url);
    const next = searchParams.get("next");
    if (next) login.searchParams.set("next", next);
    return NextResponse.redirect(login);
  }

  if (!signedIn && pathname === "/") {
    return NextResponse.rewrite(new URL("/welcome", request.url));
  }
  if (!signedIn && !onAuthPage && !PUBLIC_PATHS.has(pathname)) {
    const login = new URL("/login", request.url);
    const target = pathname + request.nextUrl.search;
    if (target !== "/") login.searchParams.set("next", target);
    return NextResponse.redirect(login);
  }
  if (signedIn && onAuthPage && !backendDown) {
    const target = signedInLoginTarget(searchParams.get("next"));
    return NextResponse.redirect(new URL(target, request.url));
  }
  const refreshed = onAuthPage ? undefined : await refreshIfExpired(request);

  const headers = new Headers(request.headers);
  headers.set(REQUESTED_PATH_HEADER, pathname + request.nextUrl.search);
  const response = NextResponse.next({ request: { headers } });
  if (refreshed === REJECTED) {
    response.cookies.delete(ACCESS_COOKIE);
    response.cookies.delete(REFRESH_COOKIE);
  } else if (refreshed) {
    setSessionCookiesOn(response, refreshed);
  }
  return response;
}

async function refreshIfExpired(
  request: NextRequest,
): Promise<Tokens | typeof REJECTED | undefined> {
  const refreshToken = request.cookies.get(REFRESH_COOKIE)?.value;
  const accessToken = request.cookies.get(ACCESS_COOKIE)?.value;
  if (!refreshToken || (accessToken && !isExpiringSoon(accessToken))) {
    return undefined;
  }
  try {
    const tokens = await refreshOnce(
      refreshToken,
      clientHeadersFrom(request.headers),
    );
    request.cookies.set(ACCESS_COOKIE, tokens.accessToken);
    request.cookies.set(REFRESH_COOKIE, tokens.refreshToken);
    return tokens;
  } catch (error) {
    if (error instanceof ApiError && error.status === 401) {
      request.cookies.delete(REFRESH_COOKIE);
      return REJECTED;
    }
    return undefined;
  }
}

export const config = {
  matcher: [
    "/((?!_next/static|_next/image|favicon.ico|icon.png|apple-icon.png|brand/|session/refresh).*)",
  ],
};

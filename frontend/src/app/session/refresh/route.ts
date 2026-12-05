import { NextRequest } from "next/server";
import { ApiError } from "@/lib/shared/api";
import { forwardedClientHeaders } from "@/lib/shared/client-headers";
import { refreshOnce, setSessionCookiesOn } from "@/lib/auth/refresh-session";
import { redirectTo } from "@/lib/shared/redirect-response";
import { safeRedirectPath, UNAVAILABLE_REASON } from "@/lib/shared/redirect";
import { ACCESS_COOKIE, REFRESH_COOKIE } from "@/lib/auth/session-cookies";

export async function GET(request: NextRequest) {
  const next = safeRedirectPath(request.nextUrl.searchParams.get("next"));
  const refreshToken = request.cookies.get(REFRESH_COOKIE)?.value;

  if (!refreshToken) return redirectTo("/login");

  try {
    const tokens = await refreshOnce(
      refreshToken,
      await forwardedClientHeaders(),
    );
    const response = redirectTo(next);
    setSessionCookiesOn(response, tokens);
    return response;
  } catch (error) {
    if (error instanceof ApiError && error.status === 409)
      return redirectTo(next);
    if (error instanceof ApiError && error.status === 401) {
      const response = redirectTo("/login");
      response.cookies.delete(ACCESS_COOKIE);
      response.cookies.delete(REFRESH_COOKIE);
      return response;
    }
    return redirectTo(`/login?reason=${UNAVAILABLE_REASON}`);
  }
}

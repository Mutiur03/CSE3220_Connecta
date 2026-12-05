export function safeRedirectPath(next: string | null | undefined): string {
  if (!next || !next.startsWith("/") || next.startsWith("//")) return "/";
  if (/[\\\t\n\r]/.test(next)) return "/";
  return next;
}

export const UNAVAILABLE_REASON = "unavailable";

export const AUTH_PATHS = new Set([
  "/login",
  "/signup",
  "/setup",
  "/welcome",
  "/forgot-password",
  "/reset-password",
]);

export function signedInLoginTarget(next: string | null | undefined): string {
  const path = safeRedirectPath(next);
  const pathname = new URL(path, "http://localhost").pathname;
  return AUTH_PATHS.has(pathname.replace(/\/+$/, "")) ? "/" : path;
}

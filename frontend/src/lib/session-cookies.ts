export const ACCESS_COOKIE = "access_token";
export const REQUESTED_PATH_HEADER = "x-requested-path";
export const REFRESH_COOKIE = "refresh_token";

const REFRESH_MAX_AGE_SECONDS = 7 * 24 * 60 * 60;

type CookieOptions = {
  httpOnly: true;
  secure: boolean;
  sameSite: "lax";
  path: "/";
  maxAge: number;
};

function options(maxAge: number, secure: boolean): CookieOptions {
  return { httpOnly: true, secure, sameSite: "lax", path: "/", maxAge };
}

export const accessCookieOptions = (expiresIn: number, secure: boolean) =>
  options(expiresIn, secure);

export const refreshCookieOptions = (secure: boolean) =>
  options(REFRESH_MAX_AGE_SECONDS, secure);

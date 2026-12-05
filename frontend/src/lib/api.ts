export function apiBaseUrl(): string {
  return (
    process.env.API_URL ??
    process.env.NEXT_PUBLIC_API_URL ??
    "http://localhost:8080"
  );
}

export type User = {
  id: string;
  email: string;
  fullName: string;
  roles: string[];
};

export type Tokens = {
  tokenType: string;
  accessToken: string;
  expiresIn: number;
  refreshToken: string;
  user: User;
};

export class ApiError extends Error {
  constructor(
    readonly status: number,
    message: string,
  ) {
    super(message);
  }
}

const NO_BODY_STATUSES = new Set([202, 204]);

export async function request<T>(
  path: string,
  init: {
    method?: string;
    body?: unknown;
    form?: FormData;
    accessToken?: string;
    headers?: Record<string, string>;
  } = {},
): Promise<T> {
  const res = await fetch(`${apiBaseUrl()}${path}`, {
    method: init.method ?? "GET",
    headers: {
      ...(init.body === undefined || init.form
        ? {}
        : { "Content-Type": "application/json" }),
      ...init.headers,
      ...(init.accessToken
        ? { Authorization: `Bearer ${init.accessToken}` }
        : {}),
    },
    body: init.form
      ? init.form
      : init.body === undefined
        ? undefined
        : JSON.stringify(init.body),
    cache: "no-store",
  });
  if (!res.ok) {
    const problem = await res.json().catch(() => ({}));
    throw new ApiError(
      res.status,
      problem.detail ?? `Request failed (${res.status})`,
    );
  }
  return NO_BODY_STATUSES.has(res.status) ? (undefined as T) : res.json();
}

export const login = (
  email: string,
  password: string,
  headers?: Record<string, string>,
) =>
  request<Tokens>("/api/auth/login", {
    method: "POST",
    body: { email, password },
    headers,
  });

export const register = (email: string, password: string, fullName: string) =>
  request<User>("/api/auth/register", {
    method: "POST",
    body: { email, password, fullName },
  });

export type SetupStatus = { setupRequired: boolean };

export const getSetupStatus = () => request<SetupStatus>("/api/setup/status");

export const setupOwner = (email: string, password: string, fullName: string) =>
  request<User>("/api/setup", {
    method: "POST",
    body: { email, password, fullName },
  });

export type InvitationPreview = {
  email: string;
  organizationName: string;
  role: string;
  inviterName: string;
  accountExists: boolean;
};

export const previewInvitation = (token: string) =>
  request<InvitationPreview>("/api/invitations/preview", {
    method: "POST",
    body: { token },
  });

export const acceptInvitationAsNewUser = (
  token: string,
  fullName: string,
  password: string,
) =>
  request<Tokens>("/api/invitations/accept-new", {
    method: "POST",
    body: { token, fullName, password },
  });

export const refresh = (
  refreshToken: string,
  headers?: Record<string, string>,
) =>
  request<Tokens>("/api/auth/refresh", {
    method: "POST",
    body: { refreshToken },
    headers,
  });

export const logout = (refreshToken: string) =>
  request<void>("/api/auth/logout", {
    method: "POST",
    body: { refreshToken },
  });

export const fetchMe = (accessToken: string) =>
  request<User>("/api/auth/me", { accessToken });

export async function getBackendStatus(): Promise<string> {
  const res = await fetch(`${apiBaseUrl()}/actuator/health`);
  if (!res.ok) throw new Error(`Backend returned ${res.status}`);
  return (await res.json()).status;
}

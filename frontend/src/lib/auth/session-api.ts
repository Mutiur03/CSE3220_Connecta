import { request } from "../shared/api";
import type { Page } from "../org/org-api";

export type DeviceSession = {
  id: string;
  userAgent: string | null;
  ip: string | null;
  location: string | null;
  createdAt: string;
  lastUsedAt: string;
  current: boolean;
};

const SESSIONS_PATH = "/api/auth/sessions";

const SESSIONS_PAGE_SIZE = 100;

export const listSessions = (accessToken: string) =>
  request<Page<DeviceSession>>(`${SESSIONS_PATH}?size=${SESSIONS_PAGE_SIZE}`, {
    accessToken,
  });

export const revokeSession = (accessToken: string, sessionId: string) =>
  request<void>(`${SESSIONS_PATH}/${encodeURIComponent(sessionId)}`, {
    method: "DELETE",
    accessToken,
  });

export const revokeOtherSessions = (accessToken: string) =>
  request<void>(SESSIONS_PATH, { method: "DELETE", accessToken });

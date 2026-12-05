import { request } from "../shared/api";
import type { Page } from "../org/org-api";

export type AdminUser = {
  id: string;
  email: string;
  fullName: string;
  enabled: boolean;
  roles: string[];
};

export const listUsers = (accessToken: string, page: number, size: number) =>
  request<Page<AdminUser>>(`/api/admin/users?page=${page}&size=${size}`, {
    accessToken,
  });

export const setUserEnabled = (
  accessToken: string,
  userId: string,
  enabled: boolean,
) =>
  request<AdminUser>(`/api/admin/users/${encodeURIComponent(userId)}`, {
    method: "PATCH",
    body: { enabled },
    accessToken,
  });

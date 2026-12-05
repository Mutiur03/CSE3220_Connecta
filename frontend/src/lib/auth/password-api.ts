import { request } from "../shared/api";

export const changePassword = (
  accessToken: string,
  currentPassword: string,
  newPassword: string,
) =>
  request<void>("/api/auth/password", {
    method: "PUT",
    body: { currentPassword, newPassword },
    accessToken,
  });

export const requestPasswordReset = (email: string) =>
  request<void>("/api/auth/password-reset-requests", {
    method: "POST",
    body: { email },
  });

export const resetPassword = (token: string, newPassword: string) =>
  request<void>("/api/auth/password-resets", {
    method: "POST",
    body: { token, newPassword },
  });

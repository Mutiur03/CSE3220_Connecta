import { beforeEach, describe, expect, it, vi } from "vitest";

const api = vi.hoisted(() => ({
  changePassword: vi.fn(),
  requestPasswordReset: vi.fn(),
  resetPassword: vi.fn(),
}));
const navigation = vi.hoisted(() => ({ redirect: vi.fn() }));
const session = vi.hoisted(() => ({ getAccessToken: vi.fn() }));
const revalidatePath = vi.hoisted(() => vi.fn());

vi.mock("next/cache", () => ({ revalidatePath }));
vi.mock("next/navigation", () => navigation);
vi.mock("./session", () => session);
vi.mock("./password-api", () => api);

import { ApiError } from "../shared/api";
import {
  changePassword,
  requestPasswordReset,
  resetPassword,
} from "./password-actions";

function form(current: string, next: string, confirm: string) {
  const data = new FormData();
  data.set("currentPassword", current);
  data.set("newPassword", next);
  data.set("confirmPassword", confirm);
  return data;
}

const VALID = form("old-password", "new-password-1", "new-password-1");

beforeEach(() => {
  vi.clearAllMocks();
  session.getAccessToken.mockResolvedValue("token");
});

describe("changePassword", () => {
  it("returns field errors without calling the backend", async () => {
    const state = await changePassword({}, form("", "short", "other"));

    expect(state.errors).toBeDefined();
    expect(api.changePassword).not.toHaveBeenCalled();
  });

  it("changes the password and says the other devices were signed out", async () => {
    api.changePassword.mockResolvedValue(undefined);

    const state = await changePassword({}, VALID);

    expect(api.changePassword).toHaveBeenCalledWith(
      "token",
      "old-password",
      "new-password-1",
    );
    expect(revalidatePath).toHaveBeenCalledWith("/settings");
    expect(state.notice).toBe(
      "Password changed. Your other devices were signed out.",
    );
  });

  it("shows a wrong current password on its field", async () => {
    api.changePassword.mockRejectedValue(
      new ApiError(422, "The current password is incorrect"),
    );

    const state = await changePassword({}, VALID);

    expect(state.errors?.currentPassword).toBe(
      "The current password is incorrect.",
    );
    expect(state.message).toBeUndefined();
  });

  it("shows an unchanged password on the new password field", async () => {
    api.changePassword.mockRejectedValue(
      new ApiError(422, "The new password must differ from the current one"),
    );

    const state = await changePassword({}, VALID);

    expect(state.errors?.newPassword).toBeDefined();
  });

  it("reports other failures in the alert line, never echoing a password", async () => {
    api.changePassword.mockRejectedValue(new ApiError(500, "boom"));

    const state = await changePassword({}, VALID);

    expect(state.message).toBe("Something went wrong. Please try again.");
    expect(JSON.stringify(state)).not.toContain("new-password-1");
  });
});

function resetForm(next: string, confirm: string) {
  const data = new FormData();
  data.set("token", "raw-token");
  data.set("newPassword", next);
  data.set("confirmPassword", confirm);
  return data;
}

describe("requestPasswordReset", () => {
  const email = (value: string) => {
    const data = new FormData();
    data.set("email", value);
    return data;
  };

  it("rejects a bad address without calling the backend", async () => {
    const state = await requestPasswordReset({}, email("nope"));

    expect(state.errors?.email).toBeDefined();
    expect(api.requestPasswordReset).not.toHaveBeenCalled();
  });

  it("gives the same notice whether or not the account exists", async () => {
    api.requestPasswordReset.mockResolvedValue(undefined);

    const state = await requestPasswordReset({}, email("jane@example.com"));

    expect(api.requestPasswordReset).toHaveBeenCalledWith("jane@example.com");
    expect(state.notice).toContain("jane@example.com");
  });
});

describe("resetPassword", () => {
  it("returns field errors without calling the backend", async () => {
    const state = await resetPassword({}, resetForm("short", "other"));

    expect(state.errors).toBeDefined();
    expect(api.resetPassword).not.toHaveBeenCalled();
  });

  it("sets the password and sends the user to sign in", async () => {
    api.resetPassword.mockResolvedValue(undefined);

    await resetPassword({}, resetForm("new-password-1", "new-password-1"));

    expect(api.resetPassword).toHaveBeenCalledWith(
      "raw-token",
      "new-password-1",
    );
    expect(navigation.redirect).toHaveBeenCalledWith("/login?reset=1");
  });

  it("tells the user to ask for a new link when it is invalid or expired", async () => {
    api.resetPassword.mockRejectedValue(
      new ApiError(422, "This password reset link is invalid or has expired"),
    );

    const state = await resetPassword(
      {},
      resetForm("new-password-1", "new-password-1"),
    );

    expect(state.message).toContain("Ask for a new link");
    expect(navigation.redirect).not.toHaveBeenCalled();
  });
});

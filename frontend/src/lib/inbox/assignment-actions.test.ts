import { beforeEach, describe, expect, it, vi } from "vitest";

const revalidatePath = vi.hoisted(() => vi.fn());
const api = vi.hoisted(() => ({
  setAssignable: vi.fn(),
}));
const session = vi.hoisted(() => ({ getAccessToken: vi.fn() }));

vi.mock("next/cache", () => ({ revalidatePath }));
vi.mock("../auth/session", () => session);
vi.mock("./assignment-api", () => api);

import { ApiError } from "../shared/api";
import { setAssignableAction } from "./assignment-actions";

const ORG = "3f2504e0-4f89-11d3-9a0c-0305e82c3301";
const MEMBER = "3f2504e0-4f89-11d3-9a0c-0305e82c3303";

beforeEach(() => {
  vi.clearAllMocks();
  session.getAccessToken.mockResolvedValue("access");
});

describe("setAssignableAction", () => {
  const switchForm = (on: boolean) => {
    const data = new FormData();
    if (on) data.set("assignable", "on");
    return data;
  };

  it("rejects a malformed member id without calling the API", async () => {
    const state = await setAssignableAction(ORG, "x", {}, switchForm(true));
    expect(state.message).toBeDefined();
    expect(api.setAssignable).not.toHaveBeenCalled();
  });

  it("saves true when the box is checked and refreshes the organization", async () => {
    api.setAssignable.mockResolvedValue({});
    const state = await setAssignableAction(ORG, MEMBER, {}, switchForm(true));
    expect(api.setAssignable).toHaveBeenCalledWith("access", ORG, MEMBER, true);
    expect(state.notice).toBe("Assignable.");
    expect(revalidatePath).toHaveBeenCalled();
  });

  it("saves false when the box is unchecked", async () => {
    api.setAssignable.mockResolvedValue({});
    const state = await setAssignableAction(ORG, MEMBER, {}, switchForm(false));
    expect(api.setAssignable).toHaveBeenCalledWith(
      "access",
      ORG,
      MEMBER,
      false,
    );
    expect(state.notice).toBe("Not assignable.");
  });

  it("returns the failure message and does not refresh", async () => {
    api.setAssignable.mockRejectedValue(new ApiError(404, "Not found."));
    const state = await setAssignableAction(ORG, MEMBER, {}, switchForm(true));
    expect(state.message).toBe("Not found.");
    expect(revalidatePath).not.toHaveBeenCalled();
  });
});

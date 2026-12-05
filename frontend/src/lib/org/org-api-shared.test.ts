import { describe, expect, it, vi } from "vitest";

const request = vi.hoisted(() => vi.fn());

vi.mock("react", () => ({
  cache: <A extends string, R>(fn: (a: A) => R) => {
    const seen = new Map<A, R>();
    return (a: A) => {
      if (!seen.has(a)) seen.set(a, fn(a));
      return seen.get(a) as R;
    };
  },
}));
vi.mock("../shared/api", () => ({ request }));

import { listMemberOrganizations } from "./org-api";

describe("listMemberOrganizations", () => {
  it("asks the backend once for two consumers of the same token", async () => {
    request.mockResolvedValue({ content: [], totalElements: 0 });
    await Promise.all([
      listMemberOrganizations("t"),
      listMemberOrganizations("t"),
    ]);
    expect(request).toHaveBeenCalledTimes(1);
    expect(request.mock.calls[0][0]).toBe("/api/organizations?page=0&size=100");
  });
});

import { describe, expect, it } from "vitest";
import { withUnreadCount } from "./unread-title";

describe("withUnreadCount", () => {
  it("prefixes the count", () => {
    expect(withUnreadCount("Inbox � Connecta", 3)).toBe("(3) Inbox � Connecta");
  });

  it("replaces an earlier prefix instead of stacking", () => {
    expect(withUnreadCount("(3) Inbox � Connecta", 5)).toBe(
      "(5) Inbox � Connecta",
    );
  });

  it("removes the prefix at zero", () => {
    expect(withUnreadCount("(3) Inbox � Connecta", 0)).toBe("Inbox � Connecta");
    expect(withUnreadCount("Inbox � Connecta", 0)).toBe("Inbox � Connecta");
  });

  it("caps the shown count at 99+", () => {
    expect(withUnreadCount("Connecta", 99)).toBe("(99) Connecta");
    expect(withUnreadCount("Connecta", 100)).toBe("(99+) Connecta");
    expect(withUnreadCount("(99+) Connecta", 120)).toBe("(99+) Connecta");
  });
});

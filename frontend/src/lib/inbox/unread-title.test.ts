import { describe, expect, it } from "vitest";
import { affectsUnreadCount, withUnreadCount } from "./unread-title";

describe("affectsUnreadCount", () => {
  it("counts again for a customer message and anything that may change many conversations", () => {
    expect(
      affectsUnreadCount({ type: "message.created", direction: "INBOUND" }),
    ).toBe(true);
    expect(affectsUnreadCount({ type: "inbox.refresh", direction: "" })).toBe(
      true,
    );
  });

  it("does not count again for our own reply, a status move or the answer to a send", () => {
    expect(
      affectsUnreadCount({ type: "message.created", direction: "OUTBOUND" }),
    ).toBe(false);
    expect(affectsUnreadCount({ type: "message.status", direction: "" })).toBe(
      false,
    );
    expect(affectsUnreadCount({ type: "send.ack", direction: "" })).toBe(false);
    expect(affectsUnreadCount({ type: "send.error", direction: "" })).toBe(
      false,
    );
  });
});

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

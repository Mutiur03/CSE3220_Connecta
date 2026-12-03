import { describe, expect, it } from "vitest";
import type { Message } from "./inbox-api";
import { unmatchedReplies, type PendingReply } from "./pending-replies";

const AT = Date.parse("2026-06-01T10:00:00Z");

const reply = (id: string, text: string): PendingReply => ({
  id,
  text,
  at: AT,
});

const message = (over: Partial<Message>): Message => ({
  id: "m",
  direction: "OUTBOUND",
  text: "hi",
  sentAt: "2026-06-01T10:00:01Z",
  senderId: "u",
  senderName: "Agent",
  status: "QUEUED",
  attachments: [],
  ...over,
});

describe("unmatchedReplies", () => {
  it("keeps a reply the list does not hold yet", () => {
    expect(unmatchedReplies([reply("p1", "hi")], [])).toHaveLength(1);
  });

  it("drops a reply once the list has an outbound message with the same text", () => {
    expect(unmatchedReplies([reply("p1", "hi")], [message({})])).toEqual([]);
  });

  it("lets one listed message cover only one reply", () => {
    const left = unmatchedReplies(
      [reply("p1", "hi"), reply("p2", "hi")],
      [message({ id: "a" })],
    );
    expect(left.map((r) => r.id)).toEqual(["p2"]);
  });

  it("does not match an older message with the same text", () => {
    const old = message({ sentAt: "2026-06-01T09:00:00Z" });
    expect(unmatchedReplies([reply("p1", "hi")], [old])).toHaveLength(1);
  });

  it("does not match an inbound message", () => {
    const inbound = message({ direction: "INBOUND" });
    expect(unmatchedReplies([reply("p1", "hi")], [inbound])).toHaveLength(1);
  });
});

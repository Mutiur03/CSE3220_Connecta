import { describe, expect, it } from "vitest";
import type { Message } from "./inbox-api";
import {
  PENDING_EXPIRES_MS,
  isWaiting,
  unmatchedReplies,
  withoutExpired,
  type PendingReply,
} from "./pending-replies";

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

describe("unmatchedReplies by server id", () => {
  it("holds an acknowledged reply once the message with its id is listed", () => {
    const acked = { ...reply("p1", "hi"), messageId: "m9", settledAt: AT };
    expect(unmatchedReplies([acked], [message({ id: "m1" })])).toHaveLength(1);
    expect(unmatchedReplies([acked], [message({ id: "m9" })])).toHaveLength(0);
  });

  it("does not let a same-text reply take the message an acknowledged one owns", () => {
    const acked = { ...reply("p1", "hi"), messageId: "m9", settledAt: AT };
    const waiting = reply("p2", "hi");
    expect(
      unmatchedReplies([waiting, acked], [message({ id: "m9" })]).map(
        (r) => r.id,
      ),
    ).toEqual(["p2"]);
  });
});

describe("withoutExpired", () => {
  it("never expires a reply whose send has not finished", () => {
    const waiting = reply("p1", "hi");
    expect(isWaiting(waiting)).toBe(true);
    expect(withoutExpired([waiting], AT + 10 * PENDING_EXPIRES_MS)).toEqual([
      waiting,
    ]);
  });

  it("measures expiry from when the send finished, not from when it was added", () => {
    const settled = { ...reply("p1", "hi"), settledAt: AT + 100_000 };
    expect(isWaiting(settled)).toBe(false);
    expect(
      withoutExpired([settled], AT + 100_000 + PENDING_EXPIRES_MS - 1),
    ).toHaveLength(1);
    expect(
      withoutExpired([settled], AT + 100_000 + PENDING_EXPIRES_MS),
    ).toEqual([]);
  });
});

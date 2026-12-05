import { describe, expect, it } from "vitest";
import type { Message } from "./inbox-api";
import { parseRealtimeEvent } from "../realtime/realtime";
import { applyThreadEvents } from "./status-patch";

const message = (over: Partial<Message>): Message => ({
  id: "m1",
  direction: "OUTBOUND",
  text: "hi",
  sentAt: "2026-06-01T10:00:00Z",
  senderId: "u",
  senderName: "Agent",
  status: "QUEUED",
  attachments: [],
  ...over,
});

const event = (body: object) =>
  parseRealtimeEvent(
    JSON.stringify({ type: "message.status", conversationId: "c1", ...body }),
  )!;

describe("applyThreadEvents", () => {
  it("moves the one message the event names", () => {
    const out = applyThreadEvents(
      [message({ id: "a" }), message({ id: "b" })],
      [event({ messageId: "b", status: "SENT" })],
    );
    expect(out.map((m) => m.status)).toEqual(["QUEUED", "SENT"]);
  });

  it("carries the failure reason of a failed message", () => {
    const out = applyThreadEvents(
      [message({})],
      [
        event({
          messageId: "m1",
          status: "FAILED",
          failureReason: "WINDOW_CLOSED",
        }),
      ],
    );
    expect(out[0]).toMatchObject({
      status: "FAILED",
      failureReason: "WINDOW_CLOSED",
    });
  });

  it("never moves a message to a lower rank, so a stale event over a newer list changes nothing", () => {
    const out = applyThreadEvents(
      [message({ status: "SENT" })],
      [
        event({ messageId: "m1", status: "SENDING" }),
        event({ messageId: "m1", status: "QUEUED" }),
      ],
    );
    expect(out[0].status).toBe("SENT");
  });

  it("walks a message through SENDING to SENT from an old QUEUED list", () => {
    const out = applyThreadEvents(
      [message({})],
      [
        event({ messageId: "m1", status: "SENDING" }),
        event({ messageId: "m1", status: "SENT" }),
      ],
    );
    expect(out[0].status).toBe("SENT");
  });

  it("ignores a status it does not know", () => {
    const list = [message({})];
    expect(
      applyThreadEvents(list, [event({ messageId: "m1", status: "BOGUS" })]),
    ).toEqual(list);
  });

  it("adds an outbound message the list does not hold, once, as the newest", () => {
    const sent = message({ id: "new", status: "QUEUED" });
    const created = parseRealtimeEvent(
      JSON.stringify({
        type: "message.created",
        conversationId: "c1",
        messageId: "new",
        direction: "OUTBOUND",
        message: sent,
      }),
    )!;
    const out = applyThreadEvents([message({ id: "old" })], [created, created]);
    expect(out.map((m) => m.id)).toEqual(["new", "old"]);
  });

  it("adds a customer's message once, never one the list already holds", () => {
    const inbound = parseRealtimeEvent(
      JSON.stringify({
        type: "message.created",
        conversationId: "c1",
        messageId: "x",
        direction: "INBOUND",
        message: message({ id: "x", direction: "INBOUND" }),
      }),
    )!;
    const list = [message({ id: "old" })];
    expect(
      applyThreadEvents(list, [inbound, inbound]).map((m) => m.id),
    ).toEqual(["x", "old"]);
    const held = [message({ id: "x", direction: "INBOUND" })];
    expect(applyThreadEvents(held, [inbound])).toEqual(held);
  });

  it("a delivery receipt moves SENT messages up to its time and no others", () => {
    const out = applyThreadEvents(
      [
        message({ id: "late", status: "SENT", sentAt: "2026-06-01T10:00:09Z" }),
        message({ id: "sent", status: "SENT", sentAt: "2026-06-01T10:00:01Z" }),
        message({
          id: "queued",
          status: "QUEUED",
          sentAt: "2026-06-01T10:00:01Z",
        }),
        message({ id: "read", status: "READ", sentAt: "2026-06-01T10:00:01Z" }),
      ],
      [event({ status: "DELIVERED", upTo: "2026-06-01T10:00:05Z" })],
    );
    expect(out.map((m) => m.status)).toEqual([
      "SENT",
      "DELIVERED",
      "QUEUED",
      "READ",
    ]);
  });

  it("a read receipt also moves delivered messages, and never an inbound one", () => {
    const out = applyThreadEvents(
      [
        message({ id: "a", status: "DELIVERED" }),
        message({ id: "b", direction: "INBOUND", status: "SENT" }),
      ],
      [event({ status: "READ", upTo: "2026-06-01T10:00:05Z" })],
    );
    expect(out.map((m) => m.status)).toEqual(["READ", "SENT"]);
  });

  it("ignores a receipt without a usable time", () => {
    const list = [message({ status: "SENT" })];
    expect(applyThreadEvents(list, [event({ status: "READ" })])).toEqual(list);
  });
});

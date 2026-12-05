import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";
import type { Message } from "./inbox-api";
import type { RealtimeEvent } from "../realtime/realtime";
import {
  createSendQueue,
  NO_ANSWER,
  type SendJob,
  type SendQueueOptions,
} from "./send-queue";

const job = (n: number, conversationId = "c1"): SendJob => ({
  clientMessageId: `client-id-${n}`,
  conversationId,
  text: `text ${n}`,
});

const answer = (
  type: "send.ack" | "send.error",
  clientMessageId: string,
  extra: Partial<RealtimeEvent> = {},
): RealtimeEvent => ({
  type,
  conversationId: "",
  messageId: "",
  channel: "",
  direction: "",
  newConversation: false,
  clientMessageId,
  ...extra,
});

const stored = { id: "m1" } as Message;

function setup(options: Partial<SendQueueOptions> = {}) {
  const frames: { clientMessageId: string; text: string }[] = [];
  const state = { open: true };
  const forgotten: string[] = [];
  const busy: boolean[] = [];
  const queue = createSendQueue({
    transmit: (frame) => {
      if (!state.open) return false;
      frames.push(JSON.parse(frame));
      return true;
    },
    forget: (j) => forgotten.push(j.clientMessageId),
    onBusyChange: (b) => busy.push(b),
    ...options,
  });
  const acked: string[] = [];
  const failed: [string, string][] = [];
  queue.listen("c1", {
    onAck: (j, message) =>
      acked.push(`${j.clientMessageId}:${message?.id ?? "none"}`),
    onFailed: (j, reason) => failed.push([j.clientMessageId, reason]),
  });
  return { queue, frames, state, forgotten, busy, acked, failed };
}

beforeEach(() => vi.useFakeTimers());
afterEach(() => vi.useRealTimers());

describe("sending", () => {
  it("writes one frame with the client id, conversation and text", () => {
    const { queue, frames } = setup();
    queue.enqueue(job(1));

    expect(frames).toEqual([
      {
        type: "send",
        clientMessageId: "client-id-1",
        conversationId: "c1",
        text: "text 1",
      },
    ]);
  });

  it("names the upload slot for a file reply", () => {
    const { queue, frames } = setup();
    queue.enqueue({ ...job(1), uploadId: "slot-1" });

    expect(frames[0]).toMatchObject({
      clientMessageId: "client-id-1",
      uploadId: "slot-1",
    });
  });

  it("holds the next reply of a conversation until the first is answered", () => {
    const { queue, frames } = setup();
    queue.enqueue(job(1));
    queue.enqueue(job(2));
    expect(frames.map((f) => f.text)).toEqual(["text 1"]);

    queue.handle(answer("send.ack", "client-id-1", { message: stored }));

    expect(frames.map((f) => f.text)).toEqual(["text 1", "text 2"]);
  });

  it("does not let one conversation hold up another", () => {
    const { queue, frames } = setup();
    queue.enqueue(job(1, "c1"));
    queue.enqueue(job(2, "c2"));

    expect(frames.map((f) => f.text)).toEqual(["text 1", "text 2"]);
  });

  it("ignores a reply it already holds", () => {
    const { queue, frames } = setup();
    queue.enqueue(job(1));
    queue.enqueue(job(1));

    expect(frames).toHaveLength(1);
    expect(queue.size).toBe(1);
  });

  it("waits for a connection and sends when one opens", () => {
    const { queue, frames, state } = setup();
    state.open = false;
    queue.enqueue(job(1));
    expect(frames).toHaveLength(0);

    state.open = true;
    queue.opened();

    expect(frames.map((f) => f.text)).toEqual(["text 1"]);
  });
});

describe("acknowledged", () => {
  it("tells the listener, forgets the stored copy and goes idle", () => {
    const { queue, acked, forgotten, busy } = setup();
    queue.enqueue(job(1));

    queue.handle(answer("send.ack", "client-id-1", { message: stored }));

    expect(acked).toEqual(["client-id-1:m1"]);
    expect(forgotten).toEqual(["client-id-1"]);
    expect(busy).toEqual([true, false]);
    expect(queue.size).toBe(0);
  });

  it("ignores an answer for a reply it does not hold", () => {
    const { queue, acked } = setup();

    queue.handle(answer("send.ack", "unknown-id-0", { message: stored }));

    expect(acked).toEqual([]);
  });
});

describe("no answer", () => {
  it("asks again with the same client id after the timeout", () => {
    const { queue, frames } = setup({ ackTimeoutMs: 1000 });
    queue.enqueue(job(1));

    vi.advanceTimersByTime(1000);

    expect(frames.map((f) => f.clientMessageId)).toEqual([
      "client-id-1",
      "client-id-1",
    ]);
  });

  it("gives up after the attempt cap and says nobody answered", () => {
    const { queue, frames, failed, forgotten } = setup({
      ackTimeoutMs: 1000,
      maxAttempts: 3,
    });
    queue.enqueue(job(1));

    vi.advanceTimersByTime(10_000);

    expect(frames).toHaveLength(3);
    expect(failed).toEqual([["client-id-1", NO_ANSWER]]);
    expect(forgotten).toEqual(["client-id-1"]);
  });

  it("resends the unanswered reply when a connection opens again", () => {
    const { queue, frames } = setup();
    queue.enqueue(job(1));

    queue.opened();

    expect(frames.map((f) => f.clientMessageId)).toEqual([
      "client-id-1",
      "client-id-1",
    ]);
  });
});

describe("refused", () => {
  it("a refusal that cannot pass fails the reply and moves on to the next", () => {
    const { queue, frames, failed } = setup();
    queue.enqueue(job(1));
    queue.enqueue(job(2));

    queue.handle(
      answer("send.error", "client-id-1", {
        code: "REFUSED",
        retryable: false,
        detail: "Replies are closed",
      }),
    );

    expect(failed).toEqual([["client-id-1", "Replies are closed"]]);
    expect(frames.map((f) => f.text)).toEqual(["text 1", "text 2"]);
  });

  it("a rate limit waits the time the server named, then sends the same reply again", () => {
    const { queue, frames, failed } = setup();
    queue.enqueue(job(1));

    queue.handle(
      answer("send.error", "client-id-1", {
        code: "RATE_LIMITED",
        retryable: true,
        retryAfterSeconds: 7,
      }),
    );
    vi.advanceTimersByTime(6999);
    expect(frames).toHaveLength(1);
    vi.advanceTimersByTime(1);

    expect(frames.map((f) => f.clientMessageId)).toEqual([
      "client-id-1",
      "client-id-1",
    ]);
    expect(failed).toEqual([]);
  });

  it("another retryable error backs off and then retries", () => {
    const { queue, frames } = setup();
    queue.enqueue(job(1));

    queue.handle(
      answer("send.error", "client-id-1", {
        code: "UNAVAILABLE",
        retryable: true,
      }),
    );
    vi.advanceTimersByTime(1000);

    expect(frames).toHaveLength(2);
  });

  it("a retryable error that keeps coming fails the reply at the cap", () => {
    const { queue, failed } = setup({ maxAttempts: 2, ackTimeoutMs: 100_000 });
    queue.enqueue(job(1));
    for (let i = 0; i < 2; i++) {
      queue.handle(
        answer("send.error", "client-id-1", {
          code: "UNAVAILABLE",
          retryable: true,
          detail: "try again",
        }),
      );
      vi.advanceTimersByTime(20_000);
    }

    expect(failed).toEqual([["client-id-1", "try again"]]);
  });
});

describe("listening", () => {
  it("an unsubscribed listener hears nothing but the reply is still forgotten", () => {
    const { queue, forgotten } = setup();
    const heard: string[] = [];
    const stop = queue.listen("c2", {
      onAck: (j) => heard.push(j.clientMessageId),
      onFailed: () => {},
    });
    stop();
    queue.enqueue(job(1, "c2"));

    queue.handle(answer("send.ack", "client-id-1", { message: stored }));

    expect(heard).toEqual([]);
    expect(forgotten).toEqual(["client-id-1"]);
  });
});

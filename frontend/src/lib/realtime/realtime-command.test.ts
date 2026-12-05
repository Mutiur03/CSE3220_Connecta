import { afterEach, describe, expect, it, vi } from "vitest";
import type { RealtimeEvent } from "./realtime";
import type { RealtimeSubscriber } from "./realtime-hub";
import {
  CommandError,
  COMMAND_NO_ANSWER,
  runCommand,
} from "./realtime-command";

const hub = vi.hoisted(() => ({
  open: true,
  frames: [] as string[],
  subscribers: new Set<unknown>(),
}));
vi.mock("./realtime-hub", () => ({
  subscribeRealtime: (_org: string, subscriber: unknown) => {
    hub.subscribers.add(subscriber);
    return () => hub.subscribers.delete(subscriber);
  },
  sendRealtimeFrame: (_org: string, frame: string) => {
    if (hub.open) hub.frames.push(frame);
    return hub.open;
  },
}));

const subscribers = () => [...hub.subscribers] as RealtimeSubscriber[];
const lastId = () => JSON.parse(hub.frames.at(-1)!).id as string;
const answer = (
  event: Partial<RealtimeEvent> & { type: RealtimeEvent["type"] },
) =>
  subscribers().forEach((s) =>
    s.onEvent?.({
      conversationId: "",
      messageId: "",
      channel: "",
      direction: "",
      newConversation: false,
      ...event,
    }),
  );

afterEach(() => {
  hub.open = true;
  hub.frames.length = 0;
  hub.subscribers.clear();
  vi.useRealTimers();
});

describe("runCommand", () => {
  it("writes one command frame and resolves with the matching result, then leaves the socket", async () => {
    const result = runCommand<{ count: number }>(
      "o",
      "conversations.unread-count",
      {},
    );
    const frame = JSON.parse(hub.frames[0]);
    expect(frame).toMatchObject({
      type: "command",
      name: "conversations.unread-count",
      args: {},
    });

    answer({
      type: "command.result",
      id: "someone-else",
      result: { count: 9 },
    });
    answer({ type: "command.result", id: frame.id, result: { count: 3 } });

    await expect(result).resolves.toEqual({ count: 3 });
    expect(hub.subscribers.size).toBe(0);
  });

  it("rejects with the server's code and detail", async () => {
    const result = runCommand("o", "conversation.assign", {});
    answer({
      type: "command.error",
      id: lastId(),
      code: "FORBIDDEN",
      detail: "Not allowed",
    });

    await expect(result).rejects.toEqual(
      new CommandError("FORBIDDEN", "Not allowed"),
    );
  });

  it("waits for a connection before writing, and writes only once", async () => {
    hub.open = false;
    const result = runCommand("o", "conversation.get", { conversationId: "c" });
    expect(hub.frames).toHaveLength(0);

    hub.open = true;
    subscribers().forEach((s) => s.onOpen?.());
    subscribers().forEach((s) => s.onOpen?.());
    expect(hub.frames).toHaveLength(1);

    answer({ type: "command.result", id: lastId(), result: null });
    await expect(result).resolves.toBeNull();
  });

  it("gives up when no answer comes in time", async () => {
    vi.useFakeTimers();
    const result = runCommand("o", "conversation.get", {}, 1000);
    vi.advanceTimersByTime(1000);

    await expect(result).rejects.toEqual(
      new CommandError("UNAVAILABLE", COMMAND_NO_ANSWER),
    );
    expect(hub.subscribers.size).toBe(0);
  });
});

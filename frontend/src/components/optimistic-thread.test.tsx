// @vitest-environment jsdom
import { act, useEffect } from "react";
import { createRoot, type Root } from "react-dom/client";
import { afterEach, describe, expect, it, vi } from "vitest";
import type { Message } from "@/lib/inbox-api";
import type { RealtimeEvent } from "@/lib/realtime";
import type { RealtimeSubscriber } from "@/lib/realtime-hub";
import OptimisticThread, {
  ThreadMessages,
  usePendingReplies,
} from "./optimistic-thread";

const commands = vi.hoisted(() => ({ listMessages: vi.fn() }));
vi.mock("@/lib/inbox-commands", () => commands);

const refresh = vi.fn();
vi.mock("next/navigation", () => ({ useRouter: () => ({ refresh }) }));

const hub = vi.hoisted(() => ({
  frames: [] as string[],
  subscribers: new Set<unknown>(),
}));
vi.mock("@/lib/realtime-hub", () => ({
  subscribeRealtime: (_org: string, subscriber: unknown) => {
    hub.subscribers.add(subscriber);
    return () => hub.subscribers.delete(subscriber);
  },
  sendRealtimeFrame: (_org: string, frame: string) => {
    hub.frames.push(frame);
    return true;
  },
}));

(
  globalThis as { IS_REACT_ACT_ENVIRONMENT?: boolean }
).IS_REACT_ACT_ENVIRONMENT = true;

type Replies = NonNullable<ReturnType<typeof usePendingReplies>>;
const held: { current: Replies | null } = { current: null };
function Probe() {
  const found = usePendingReplies();
  useEffect(() => {
    held.current = found;
  });
  return null;
}
const replies = () => held.current!;

let mounted: { container: HTMLDivElement; root: Root } | null = null;
let orgs = 0;
afterEach(() => {
  if (mounted) act(() => mounted!.root.unmount());
  mounted?.container.remove();
  mounted = null;
  hub.frames.length = 0;
  hub.subscribers.clear();
  refresh.mockClear();
});

function mount(messages: Message[] = [], live = true) {
  const container = document.createElement("div");
  document.body.appendChild(container);
  const root = createRoot(container);
  mounted = { container, root };
  // A new organization per test: the send queue of an organization outlives a mounted thread.
  const orgId = `org-${orgs++}`;
  act(() =>
    root.render(
      <OptimisticThread
        orgId={orgId}
        conversationId="c"
        messages={messages}
        live={live}
        sender={{ id: "u", name: "Agent" }}
      >
        <Probe />
        <ThreadMessages now={new Date("2026-12-05T10:00:00Z")} />
      </OptimisticThread>,
    ),
  );
}

/** What the socket delivers to everyone joined to it, the send queue included. */
const deliver = (
  event: Partial<RealtimeEvent> & { type: RealtimeEvent["type"] },
) =>
  act(() => {
    for (const s of hub.subscribers as Set<RealtimeSubscriber>)
      s.onEvent?.({
        conversationId: "",
        messageId: "",
        channel: "",
        direction: "",
        newConversation: false,
        ...event,
      });
  });

const sentFrames = () =>
  hub.frames.map(
    (f) =>
      JSON.parse(f) as {
        type: string;
        clientMessageId: string;
        conversationId: string;
        text: string;
      },
  );

const stored = (id: string, text: string): Message => ({
  id,
  direction: "OUTBOUND",
  text,
  sentAt: new Date().toISOString(),
  senderId: "u",
  senderName: "Agent",
  status: "QUEUED",
  attachments: [],
});

/** True when the page asks before unloading. */
const guarded = () => {
  const event = new Event("beforeunload", { cancelable: true });
  window.dispatchEvent(event);
  return event.defaultPrevented;
};

describe("OptimisticThread leave guard", () => {
  it("does not prompt when nothing waits", () => {
    mount();
    expect(guarded()).toBe(false);
  });

  it("prompts while a reply waits and stops once the server acknowledged it", () => {
    mount();
    act(() => {
      replies().add("hello");
    });
    expect(guarded()).toBe(true);
    const [frame] = sentFrames();
    deliver({
      type: "send.ack",
      clientMessageId: frame.clientMessageId,
      message: stored("m1", "hello"),
    });
    expect(guarded()).toBe(false);
  });

  it("stops prompting when a refused reply leaves the thread", () => {
    mount();
    act(() => {
      replies().add("hello");
    });
    const [frame] = sentFrames();
    deliver({
      type: "send.error",
      clientMessageId: frame.clientMessageId,
      code: "NOT_FOUND",
      retryable: false,
      detail: "Conversation not found",
    });
    expect(guarded()).toBe(false);
  });
});

describe("OptimisticThread sending", () => {
  it("sends the reply over the socket under its own id, never through a form action", () => {
    mount();
    let id = "";
    act(() => {
      id = replies().add("hello");
    });

    expect(sentFrames()).toEqual([
      { type: "send", clientMessageId: id, conversationId: "c", text: "hello" },
    ]);
  });

  it("shows the reply as queued at once and swaps it for the server copy once acknowledged", () => {
    mount();
    act(() => {
      replies().add("hello");
    });
    expect(mounted!.container.textContent).toContain("hello");
    const [frame] = sentFrames();

    deliver({
      type: "send.ack",
      clientMessageId: frame.clientMessageId,
      message: stored("m1", "hello"),
    });

    expect(mounted!.container.textContent?.match(/hello/g)).toHaveLength(1);
  });

  it("keeps replies in order: the second waits for the first answer", () => {
    mount();
    act(() => {
      replies().add("one");
      replies().add("two");
    });
    expect(sentFrames().map((f) => f.text)).toEqual(["one"]);

    deliver({
      type: "send.ack",
      clientMessageId: sentFrames()[0].clientMessageId,
      message: stored("m1", "one"),
    });

    expect(sentFrames().map((f) => f.text)).toEqual(["one", "two"]);
  });

  it("tells the composer why a reply was refused", () => {
    mount();
    const refused = vi.fn();
    act(() => {
      replies().add("hello", refused);
    });
    deliver({
      type: "send.error",
      clientMessageId: sentFrames()[0].clientMessageId,
      code: "REFUSED",
      retryable: false,
      detail: "Replies are closed",
    });

    expect(refused).toHaveBeenCalledWith("Replies are closed");
  });

  it("sends from an older page of history but shows the reply only on the newest page", () => {
    mount([], false);
    act(() => {
      replies().add("from the past");
    });
    expect(JSON.parse(hub.frames[0]).text).toBe("from the past");
    expect(mounted!.container.textContent).not.toContain("from the past");
  });
});

describe("OptimisticThread live updates", () => {
  const inbound = (id: string, text: string): Message => ({
    id,
    direction: "INBOUND",
    text,
    sentAt: "2026-12-05T09:59:00Z",
    senderId: null,
    senderName: null,
    status: "SENT",
    attachments: [],
  });

  it("shows a customer's message from the socket at once, with no request", () => {
    mount([]);
    deliver({
      type: "message.created",
      conversationId: "c",
      messageId: "in-1",
      direction: "INBOUND",
      message: inbound("in-1", "is it in stock?"),
    });
    expect(mounted!.container.textContent).toContain("is it in stock?");
    expect(commands.listMessages).not.toHaveBeenCalled();
  });

  it("reads the newest page over the socket when the conversation changed in another way", async () => {
    vi.useFakeTimers();
    try {
      commands.listMessages.mockResolvedValue({
        content: [inbound("in-2", "photo copy ready")],
        page: 0,
        size: 30,
        totalElements: 1,
      });
      mount([]);
      deliver({ type: "participant.updated", conversationId: "c" });
      await act(async () => {
        await vi.advanceTimersByTimeAsync(300);
      });
      expect(commands.listMessages).toHaveBeenCalledWith(
        expect.any(String),
        "c",
        0,
        30,
      );
      expect(mounted!.container.textContent).toContain("photo copy ready");
    } finally {
      vi.useRealTimers();
    }
  });
});

describe("OptimisticThread refetching", () => {
  it("never refetches the page while a reply waits (the socket pushes its state)", () => {
    vi.useFakeTimers();
    try {
      mount();
      act(() => {
        replies().add("hello");
      });
      act(() => {
        vi.advanceTimersByTime(30_000);
      });
      expect(refresh).not.toHaveBeenCalled();
    } finally {
      vi.useRealTimers();
    }
  });
});

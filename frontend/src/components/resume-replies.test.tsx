// @vitest-environment jsdom
import { act, StrictMode } from "react";
import { createRoot } from "react-dom/client";
import { afterEach, describe, expect, it, vi } from "vitest";
import type { Message } from "@/lib/inbox-api";
import { loadOutbox, outboxKey } from "@/lib/outbox";
import type { RealtimeSubscriber } from "@/lib/realtime-hub";
import OptimisticThread from "./optimistic-thread";
import ReplyComposer from "./reply-composer";

vi.mock("next/navigation", () => ({ useRouter: () => ({ refresh: vi.fn() }) }));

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

const NOW = Date.now();
// A new organization per test: an organization's send queue outlives a mounted thread.
let orgs = 0;
let orgId = "";
const key = () => outboxKey(orgId, "c");
const seed = (...texts: string[]) =>
  localStorage.setItem(
    key(),
    JSON.stringify(
      texts.map((text, i) => ({ id: `pending-${i}-seed`, text, at: NOW })),
    ),
  );
const held = (text: string): Message => ({
  id: `m-${text}`,
  direction: "OUTBOUND",
  text,
  sentAt: new Date(NOW + 1000).toISOString(),
  senderId: "u",
  senderName: "Agent",
  status: "SENT",
  attachments: [],
});

type Frame = { clientMessageId: string; conversationId: string; text: string };
const frames = (): Frame[] => hub.frames.map((f) => JSON.parse(f) as Frame);
const sentTexts = () => frames().map((f) => f.text);

/** The server acknowledges the reply it was sent last. */
const ackLast = () =>
  act(() => {
    const last = frames().at(-1)!;
    for (const s of hub.subscribers as Set<RealtimeSubscriber>)
      s.onEvent?.({
        type: "send.ack",
        conversationId: "",
        messageId: "",
        channel: "",
        direction: "",
        newConversation: false,
        clientMessageId: last.clientMessageId,
        message: { ...held(last.text), id: `m-${last.clientMessageId}` },
      });
  });

const roots: { unmount: () => void }[] = [];
afterEach(() => {
  roots.splice(0).forEach((r) => act(() => r.unmount()));
  localStorage.clear();
  document.body.innerHTML = "";
  hub.frames.length = 0;
  hub.subscribers.clear();
});

const action = vi.fn(async () => ({}));

async function mount(
  messages: Message[],
  conversationId = "c",
  strict = false,
) {
  const container = document.createElement("div");
  document.body.appendChild(container);
  const root = createRoot(container);
  roots.push(root);
  const tree = (
    <OptimisticThread
      orgId={orgId}
      conversationId={conversationId}
      messages={messages}
      live
      sender={{ id: "u", name: "Agent" }}
    >
      <ReplyComposer action={action} attachAction={async () => ({})} />
    </OptimisticThread>
  );
  await act(async () =>
    root.render(strict ? <StrictMode>{tree}</StrictMode> : tree),
  );
  return container;
}

describe("resuming the outbox after a reload", () => {
  const fresh = () => {
    orgId = `org-${orgs++}`;
    action.mockClear();
  };

  it("resends the saved replies in order, one at a time, under their saved ids", async () => {
    fresh();
    seed("one", "two", "three");
    await mount([]);
    expect(sentTexts()).toEqual(["one"]);
    expect(frames()[0].clientMessageId).toBe("pending-0-seed");
    ackLast();
    ackLast();
    ackLast();
    expect(sentTexts()).toEqual(["one", "two", "three"]);
    expect(loadOutbox(key())).toEqual([]);
    expect(action).not.toHaveBeenCalled();
  });

  it("does not resend what the server already holds", async () => {
    fresh();
    seed("one", "two", "three");
    await mount([held("two")]);
    ackLast();
    ackLast();
    expect(sentTexts()).toEqual(["one", "three"]);
    expect(loadOutbox(key())).toEqual([]);
  });

  it("lets one listed message cover only one reply", async () => {
    fresh();
    seed("hi", "hi");
    await mount([held("hi")]);
    ackLast();
    expect(sentTexts()).toEqual(["hi"]);
  });

  it("sends once under strict mode's double mount", async () => {
    fresh();
    seed("one", "two");
    await mount([], "c", true);
    ackLast();
    ackLast();
    expect(sentTexts()).toEqual(["one", "two"]);
  });

  it("never sends another conversation's replies", async () => {
    fresh();
    seed("one");
    await mount([], "other");
    expect(sentTexts()).toEqual([]);
    expect(loadOutbox(key())).toHaveLength(1);
  });

  it("keeps a submitted reply in the outbox until the server acknowledged it, and never calls the action", async () => {
    fresh();
    const container = await mount([]);
    const box = container.querySelector("textarea")!;
    await act(async () => {
      Object.getOwnPropertyDescriptor(
        HTMLTextAreaElement.prototype,
        "value",
      )!.set!.call(box, "hello");
      box.dispatchEvent(new Event("input", { bubbles: true }));
    });
    await act(async () => container.querySelector("form")!.requestSubmit());
    expect(loadOutbox(key()).map((e) => e.text)).toEqual(["hello"]);
    expect(sentTexts()).toEqual(["hello"]);

    ackLast();

    expect(loadOutbox(key())).toEqual([]);
    expect(action).not.toHaveBeenCalled();
  });

  it("puts a refused reply back in the box and says why", async () => {
    fresh();
    const container = await mount([]);
    const box = container.querySelector("textarea")!;
    await act(async () => {
      Object.getOwnPropertyDescriptor(
        HTMLTextAreaElement.prototype,
        "value",
      )!.set!.call(box, "hello");
      box.dispatchEvent(new Event("input", { bubbles: true }));
    });
    await act(async () => container.querySelector("form")!.requestSubmit());

    act(() => {
      for (const s of hub.subscribers as Set<RealtimeSubscriber>)
        s.onEvent?.({
          type: "send.error",
          conversationId: "",
          messageId: "",
          channel: "",
          direction: "",
          newConversation: false,
          clientMessageId: frames()[0].clientMessageId,
          code: "REFUSED",
          retryable: false,
          detail: "Replies are closed",
        });
    });

    expect(box.value).toBe("hello");
    expect(container.textContent).toContain("Replies are closed");
  });
});

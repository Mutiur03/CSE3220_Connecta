// @vitest-environment jsdom
import { act, StrictMode } from "react";
import { createRoot } from "react-dom/client";
import { afterEach, describe, expect, it, vi } from "vitest";
import type { Message } from "@/lib/inbox-api";
import { loadOutbox, outboxKey } from "@/lib/outbox";
import OptimisticThread from "./optimistic-thread";
import ReplyComposer from "./reply-composer";

vi.mock("next/navigation", () => ({ useRouter: () => ({ refresh: vi.fn() }) }));
vi.mock("@/lib/realtime-hub", () => ({ subscribeRealtime: () => () => {} }));
(
  globalThis as { IS_REACT_ACT_ENVIRONMENT?: boolean }
).IS_REACT_ACT_ENVIRONMENT = true;

const KEY = outboxKey("o", "c");
const NOW = Date.now();
const seed = (...texts: string[]) =>
  localStorage.setItem(
    KEY,
    JSON.stringify(texts.map((text, i) => ({ id: `p${i}`, text, at: NOW }))),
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

const roots: { unmount: () => void }[] = [];
afterEach(() => {
  roots.splice(0).forEach((r) => act(() => r.unmount()));
  localStorage.clear();
  document.body.innerHTML = "";
});

/** Mounts the thread and composer; resolves each send when the test says so. */
async function mount(
  messages: Message[],
  conversationId = "c",
  strict = false,
) {
  const sent: string[] = [];
  const action = vi.fn(async (_: object, data: FormData) => {
    sent.push(String(data.get("text")));
    return {};
  });
  const container = document.createElement("div");
  document.body.appendChild(container);
  const root = createRoot(container);
  roots.push(root);
  const tree = (
    <OptimisticThread
      orgId="o"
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
  return sent;
}

describe("resuming the outbox after a reload", () => {
  it("resends the saved replies in order and clears them once sent", async () => {
    seed("one", "two", "three");
    const sent = await mount([]);
    expect(sent).toEqual(["one", "two", "three"]);
    expect(loadOutbox(KEY)).toEqual([]);
  });

  it("does not resend what the server already holds", async () => {
    seed("one", "two", "three");
    const sent = await mount([held("two")]);
    expect(sent).toEqual(["one", "three"]);
    expect(loadOutbox(KEY)).toEqual([]);
  });

  it("lets one listed message cover only one reply", async () => {
    seed("hi", "hi");
    const sent = await mount([held("hi")]);
    expect(sent).toEqual(["hi"]);
  });

  it("sends once under strict mode's double mount", async () => {
    seed("one", "two");
    const sent = await mount([], "c", true);
    expect(sent).toEqual(["one", "two"]);
  });

  it("never sends another conversation's replies", async () => {
    seed("one");
    const sent = await mount([], "other");
    expect(sent).toEqual([]);
    expect(loadOutbox(KEY)).toHaveLength(1);
  });

  it("keeps a submitted reply in the outbox until its send finishes", async () => {
    let finish: (state: object) => void = () => {};
    const container = document.createElement("div");
    document.body.appendChild(container);
    const root = createRoot(container);
    roots.push(root);
    await act(async () =>
      root.render(
        <OptimisticThread
          orgId="o"
          conversationId="c"
          messages={[]}
          live
          sender={{ id: "u", name: "Agent" }}
        >
          <ReplyComposer
            action={() => new Promise((resolve) => (finish = resolve))}
            attachAction={async () => ({})}
          />
        </OptimisticThread>,
      ),
    );
    const box = container.querySelector("textarea")!;
    await act(async () => {
      Object.getOwnPropertyDescriptor(
        HTMLTextAreaElement.prototype,
        "value",
      )!.set!.call(box, "hello");
      box.dispatchEvent(new Event("input", { bubbles: true }));
    });
    await act(async () => container.querySelector("form")!.requestSubmit());
    expect(loadOutbox(KEY).map((e) => e.text)).toEqual(["hello"]);
    await act(async () => finish({}));
    expect(loadOutbox(KEY)).toEqual([]);
  });
});

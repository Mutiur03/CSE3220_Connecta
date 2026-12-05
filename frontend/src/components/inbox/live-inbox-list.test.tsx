// @vitest-environment jsdom
import { act } from "react";
import { createRoot, type Root } from "react-dom/client";
import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";
import type { Conversation } from "@/lib/inbox/inbox-api";
import type { Page } from "@/lib/org/org-api";
import type { RealtimeEvent } from "@/lib/realtime/realtime";
import type { RealtimeSubscriber } from "@/lib/realtime/realtime-hub";
import LiveInboxList from "./live-inbox-list";

const hub = vi.hoisted(() => ({ subscribers: new Set<unknown>() }));
vi.mock("@/lib/realtime/realtime-hub", () => ({
  subscribeRealtime: (_org: string, subscriber: unknown) => {
    hub.subscribers.add(subscriber);
    return () => hub.subscribers.delete(subscriber);
  },
}));
const commands = vi.hoisted(() => ({
  listConversations: vi.fn(),
  countUnassigned: vi.fn(),
}));
vi.mock("@/lib/inbox/inbox-commands", () => commands);
vi.mock("next/navigation", () => ({ useRouter: () => ({ refresh: vi.fn() }) }));
vi.mock("./inbox-list-pane", () => ({
  default: (props: {
    conversations: Page<Conversation>;
    unassignedCount: number | null;
  }) => (
    <p>
      {props.conversations.totalElements} rows, {props.unassignedCount}{" "}
      unassigned
    </p>
  ),
}));
(
  globalThis as { IS_REACT_ACT_ENVIRONMENT?: boolean }
).IS_REACT_ACT_ENVIRONMENT = true;

const page = (total: number): Page<Conversation> => ({
  content: [],
  page: 0,
  size: 20,
  totalElements: total,
});

const deliver = (type: RealtimeEvent["type"]) =>
  act(async () => {
    for (const s of hub.subscribers as Set<RealtimeSubscriber>)
      s.onEvent?.({
        type,
        conversationId: "c",
        messageId: "",
        channel: "",
        direction: "INBOUND",
        newConversation: false,
      });
    await vi.advanceTimersByTimeAsync(300);
  });

let container: HTMLDivElement;
let root: Root;
beforeEach(() => {
  vi.useFakeTimers();
  container = document.createElement("div");
  document.body.append(container);
  root = createRoot(container);
  commands.listConversations.mockResolvedValue(page(5));
  commands.countUnassigned.mockResolvedValue(2);
});
afterEach(() => {
  act(() => root.unmount());
  container.remove();
  hub.subscribers.clear();
  vi.clearAllMocks();
  vi.useRealTimers();
});

const mount = () =>
  act(() =>
    root.render(
      <LiveInboxList
        orgId="o"
        filters={{ tab: "OPEN" }}
        page={0}
        conversations={page(1)}
        unassignedCount={0}
        headingLevel={1}
        now={new Date("2026-12-05T10:00:00Z")}
      />,
    ),
  );

describe("LiveInboxList", () => {
  it("shows the server's rows, then the rows the socket reads after a new message", async () => {
    mount();
    expect(container.textContent).toBe("1 rows, 0 unassigned");

    await deliver("message.created");

    expect(commands.listConversations).toHaveBeenCalledWith(
      "o",
      { tab: "OPEN" },
      0,
      20,
    );
    expect(container.textContent).toBe("5 rows, 2 unassigned");
  });

  it("reads nothing for a status tick or the answer to its own command", async () => {
    mount();
    await deliver("message.status");
    await deliver("command.result");
    expect(commands.listConversations).not.toHaveBeenCalled();
  });

  it("reads once for a burst of events", async () => {
    mount();
    await act(async () => {
      for (const s of hub.subscribers as Set<RealtimeSubscriber>)
        for (let i = 0; i < 5; i++)
          s.onEvent?.({
            type: "conversation.updated",
            conversationId: "c",
            messageId: "",
            channel: "",
            direction: "",
            newConversation: false,
          });
      await vi.advanceTimersByTimeAsync(300);
    });
    expect(commands.listConversations).toHaveBeenCalledTimes(1);
  });
});

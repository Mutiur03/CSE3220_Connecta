// @vitest-environment jsdom
import { act } from "react";
import { createRoot, type Root } from "react-dom/client";
import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";
import type { ConversationDetail } from "@/lib/inbox/inbox-api";
import type { RealtimeEvent } from "@/lib/realtime/realtime";
import type { RealtimeSubscriber } from "@/lib/realtime/realtime-hub";
import {
  LiveConversationProvider,
  useLiveConversation,
} from "./live-conversation";

const hub = vi.hoisted(() => ({ subscribers: new Set<unknown>() }));
vi.mock("@/lib/realtime/realtime-hub", () => ({
  subscribeRealtime: (_org: string, subscriber: unknown) => {
    hub.subscribers.add(subscriber);
    return () => hub.subscribers.delete(subscriber);
  },
}));
const commands = vi.hoisted(() => ({ getConversation: vi.fn() }));
vi.mock("@/lib/inbox/inbox-commands", () => commands);
vi.mock("next/navigation", () => ({ useRouter: () => ({ refresh: vi.fn() }) }));
(
  globalThis as { IS_REACT_ACT_ENVIRONMENT?: boolean }
).IS_REACT_ACT_ENVIRONMENT = true;

const detail = (status: "OPEN" | "CLOSED") =>
  ({ id: "c", status }) as ConversationDetail;

function Status() {
  return <p>{useLiveConversation()?.status}</p>;
}

const deliver = (type: RealtimeEvent["type"], conversationId: string) =>
  act(async () => {
    for (const s of hub.subscribers as Set<RealtimeSubscriber>)
      s.onEvent?.({
        type,
        conversationId,
        messageId: "",
        channel: "",
        direction: "",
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
  commands.getConversation.mockResolvedValue(detail("CLOSED"));
  act(() =>
    root.render(
      <LiveConversationProvider orgId="o" conversation={detail("OPEN")}>
        <Status />
      </LiveConversationProvider>,
    ),
  );
});
afterEach(() => {
  act(() => root.unmount());
  container.remove();
  hub.subscribers.clear();
  vi.clearAllMocks();
  vi.useRealTimers();
});

describe("LiveConversationProvider", () => {
  it("reads the conversation again over the socket when the server says it changed", async () => {
    expect(container.textContent).toBe("OPEN");

    await deliver("conversation.updated", "c");

    expect(commands.getConversation).toHaveBeenCalledWith("o", "c");
    expect(container.textContent).toBe("CLOSED");
  });

  it("ignores another conversation's events", async () => {
    await deliver("conversation.updated", "other");

    expect(commands.getConversation).not.toHaveBeenCalled();
    expect(container.textContent).toBe("OPEN");
  });
});

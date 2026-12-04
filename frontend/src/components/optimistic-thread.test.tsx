// @vitest-environment jsdom
import { act, useEffect } from "react";
import { createRoot, type Root } from "react-dom/client";
import { afterEach, describe, expect, it, vi } from "vitest";
import OptimisticThread, { usePendingReplies } from "./optimistic-thread";

const refresh = vi.fn();
vi.mock("next/navigation", () => ({ useRouter: () => ({ refresh }) }));
vi.mock("@/lib/realtime-hub", () => ({ subscribeRealtime: () => () => {} }));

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
afterEach(() => {
  if (mounted) act(() => mounted!.root.unmount());
  mounted?.container.remove();
  mounted = null;
});

function mount() {
  const container = document.createElement("div");
  document.body.appendChild(container);
  const root = createRoot(container);
  mounted = { container, root };
  act(() =>
    root.render(
      <OptimisticThread
        orgId="o"
        conversationId="c"
        messages={[]}
        live
        sender={{ id: "u", name: "Agent" }}
      >
        <Probe />
      </OptimisticThread>,
    ),
  );
}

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

  it("prompts while a reply waits and stops once its send finished", () => {
    mount();
    let id = "";
    act(() => {
      id = replies().add("hello");
    });
    expect(guarded()).toBe(true);
    act(() => replies().settle(id));
    expect(guarded()).toBe(false);
  });

  it("stops prompting when a refused reply is dropped", () => {
    mount();
    let id = "";
    act(() => {
      id = replies().add("hello");
    });
    act(() => replies().drop(id));
    expect(guarded()).toBe(false);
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

// @vitest-environment jsdom
import { act } from "react";
import { createRoot, type Root } from "react-dom/client";
import { afterEach, beforeEach, describe, expect, it } from "vitest";
import type { Message, MessageStatus } from "@/lib/inbox/inbox-api";
import MessageStatusAnnouncer from "./message-status-announcer";

(
  globalThis as { IS_REACT_ACT_ENVIRONMENT?: boolean }
).IS_REACT_ACT_ENVIRONMENT = true;

let container: HTMLDivElement;
let root: Root;
beforeEach(() => {
  container = document.createElement("div");
  document.body.appendChild(container);
  root = createRoot(container);
});
afterEach(() => {
  act(() => root.unmount());
  container.remove();
});

const out = (status: MessageStatus): Message[] => [
  {
    id: "1",
    direction: "OUTBOUND",
    text: "Hi",
    sentAt: "2026-06-01T10:00:00Z",
    senderId: null,
    senderName: null,
    status,
    failureReason: status === "FAILED" ? "SEND_FAILED" : null,
    attachments: [],
  },
];
const region = () => container.querySelector("[role=status]");

describe("MessageStatusAnnouncer", () => {
  it("is a polite status region, never an alert, and starts silent", () => {
    act(() => root.render(<MessageStatusAnnouncer messages={out("QUEUED")} />));
    expect(region()?.getAttribute("aria-live")).toBe("polite");
    expect(container.querySelector("[role=alert]")).toBeNull();
    expect(region()?.textContent).toBe("");
  });

  it("announces a move to a final state, not the waiting ones", () => {
    act(() => root.render(<MessageStatusAnnouncer messages={out("QUEUED")} />));
    act(() =>
      root.render(<MessageStatusAnnouncer messages={out("SENDING")} />),
    );
    expect(region()?.textContent).toBe("");
    act(() => root.render(<MessageStatusAnnouncer messages={out("SENT")} />));
    expect(region()?.textContent).toBe("Message sent");
    act(() => root.render(<MessageStatusAnnouncer messages={out("FAILED")} />));
    expect(region()?.textContent).toContain("Message not sent");
  });
});

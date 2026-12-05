// @vitest-environment jsdom
import { act } from "react";
import { createRoot, type Root } from "react-dom/client";
import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";
import {
  DeliveryMark,
  SendProblem,
  statusAnnouncement,
} from "./message-status";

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
  vi.unstubAllGlobals();
});

const copyButton = () =>
  [...container.querySelectorAll("button")].find(
    (b) => b.textContent === "Copy text",
  ) as HTMLButtonElement;

const renderFailed = () =>
  act(() =>
    root.render(
      <SendProblem status="FAILED" failureReason="SEND_FAILED" text="Hello" />,
    ),
  );

describe("DeliveryMark", () => {
  it("hides the check icons from assistive tech and keeps the word", () => {
    act(() => root.render(<DeliveryMark status="READ" />));
    expect(container.textContent).toBe("Seen");
    expect(container.querySelector("[aria-hidden=true]")).not.toBeNull();
  });
});

describe("SendProblem", () => {
  it("copies the unsent text and says so", async () => {
    const writeText = vi.fn().mockResolvedValue(undefined);
    vi.stubGlobal("navigator", { clipboard: { writeText } });
    renderFailed();
    await act(async () => copyButton().click());
    expect(writeText).toHaveBeenCalledWith("Hello");
    expect(container.querySelector("[role=status]")?.textContent).toBe(
      "Copied",
    );
  });

  it("does not crash without a clipboard and tells the agent", async () => {
    vi.stubGlobal("navigator", {});
    renderFailed();
    await act(async () => copyButton().click());
    expect(container.querySelector("[role=status]")?.textContent).toContain(
      "Could not copy",
    );
  });
});

describe("DeliveryMark states", () => {
  it.each([
    ["QUEUED", "Queued"],
    ["SENDING", "Sending"],
    ["SENT", "Sent"],
    ["DELIVERED", "Delivered"],
    ["READ", "Seen"],
  ] as const)("%s reads %s with a decorative icon", (status, word) => {
    act(() => root.render(<DeliveryMark status={status} />));
    expect(container.textContent).toBe(word);
    expect(container.querySelector("[aria-hidden=true] svg")).not.toBeNull();
  });
});

describe("SendProblem copy and resend", () => {
  const resend = vi.fn().mockResolvedValue({});
  const dialog = () => container.querySelector("dialog") as HTMLDialogElement;
  const resendButton = () =>
    [...container.querySelectorAll("form > button")].find(
      (b) => b.textContent === "Resend",
    ) as HTMLButtonElement;

  it.each([
    ["WINDOW_CLOSED", "The reply window was closed"],
    ["SEND_FAILED", "Meta could not deliver this message"],
    ["TOKEN_INVALID", "The channel needs to be reconnected"],
    ["RETRIES_EXHAUSTED", "Meta kept refusing this message"],
  ] as const)("FAILED with %s says why", (reason, copy) => {
    act(() =>
      root.render(
        <SendProblem status="FAILED" failureReason={reason} text="Hi" />,
      ),
    );
    expect(container.textContent).toContain("Not sent");
    expect(container.textContent).toContain(copy);
  });

  it("UNCERTAIN says it may not have been delivered", () => {
    act(() =>
      root.render(
        <SendProblem status="UNCERTAIN" failureReason={null} text="Hi" />,
      ),
    );
    expect(container.textContent).toContain("May not have been delivered");
  });

  it("asks before resending and sends nothing until confirmed", async () => {
    HTMLDialogElement.prototype.showModal = vi.fn(function (
      this: HTMLDialogElement,
    ) {
      this.setAttribute("open", "");
    });
    HTMLDialogElement.prototype.close = vi.fn(function (
      this: HTMLDialogElement,
    ) {
      this.removeAttribute("open");
    });
    resend.mockClear();
    act(() =>
      root.render(
        <SendProblem
          status="UNCERTAIN"
          failureReason={null}
          text="Hi there"
          resend={resend}
        />,
      ),
    );
    act(() => resendButton().click());
    expect(dialog().hasAttribute("open")).toBe(true);
    expect(dialog().textContent).toContain("may already have been delivered");
    expect(dialog().textContent).toContain("Hi there");
    expect(resend).not.toHaveBeenCalled();
    const confirm = [...dialog().querySelectorAll("button")].find(
      (b) => b.textContent === "Resend",
    ) as HTMLButtonElement;
    await act(async () => confirm.click());
    expect(resend).toHaveBeenCalledTimes(1);
  });

  it("offers no Resend without a text or an action", () => {
    act(() =>
      root.render(
        <SendProblem status="FAILED" failureReason={null} text="Hi" />,
      ),
    );
    expect(container.querySelector("dialog")).toBeNull();
  });
});

describe("statusAnnouncement", () => {
  it("speaks final states and stays quiet while waiting", () => {
    expect(statusAnnouncement("QUEUED")).toBeNull();
    expect(statusAnnouncement("SENDING")).toBeNull();
    expect(statusAnnouncement("DELIVERED")).toBe("Message delivered");
    expect(statusAnnouncement("UNCERTAIN")).toBe(
      "Message may not have been delivered",
    );
    expect(statusAnnouncement("FAILED", "WINDOW_CLOSED")).toBe(
      "Message not sent. The reply window was closed",
    );
  });
});

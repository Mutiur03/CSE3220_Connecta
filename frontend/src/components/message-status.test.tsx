// @vitest-environment jsdom
import { act } from "react";
import { createRoot, type Root } from "react-dom/client";
import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";
import { DeliveryMark, SendProblem } from "./message-status";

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
    expect(container.textContent).toBe("Read");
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

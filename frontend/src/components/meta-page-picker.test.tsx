import { renderToStaticMarkup } from "react-dom/server";
import { describe, expect, it } from "vitest";
import type { MetaAvailablePage } from "@/lib/meta-api";
import { connectionHealthNotice } from "@/lib/meta-view";
import MetaPagePicker from "./meta-page-picker";

const noop = async () => ({});

const pages: MetaAvailablePage[] = [
  { pageId: "p1", name: "Shop Dhaka", connected: true },
  { pageId: "p2", name: "Shop Sylhet", connected: false },
];

const html = (list: MetaAvailablePage[]) =>
  renderToStaticMarkup(<MetaPagePicker pages={list} action={noop} />);

describe("MetaPagePicker", () => {
  it("lists each Page, and marks the connected ones as done", () => {
    const markup = html(pages);

    expect(markup).toContain("Shop Dhaka");
    expect(markup).toContain("Shop Sylhet");
    expect(markup).toContain("Connected");
    expect(markup).toContain("Not connected");
  });

  it("ticks a connected Page by default and leaves it tickable, so submitting re-subscribes it", () => {
    const tags = html(pages).match(/<input[^>]*>/g) ?? [];
    const tagFor = (pageId: string) =>
      tags.find((tag) => tag.includes(`value="${pageId}"`)) ?? "";

    expect(tagFor("p1")).toContain('checked=""');
    expect(tagFor("p1")).not.toContain('disabled=""');
    expect(tagFor("p2")).not.toContain('checked=""');
  });

  it("shows the last webhook line only for a connected Page", () => {
    const markup = renderToStaticMarkup(
      <MetaPagePicker
        pages={pages}
        webhookLines={{
          p1: "Last webhook 5 minutes ago",
          p2: "No webhook received yet",
        }}
        action={noop}
      />,
    );

    expect(markup).toContain("Last webhook 5 minutes ago");
    expect(markup).not.toContain("No webhook received yet");
  });

  it("shows a warning only under the Page it is for", () => {
    const markup = renderToStaticMarkup(
      <MetaPagePicker
        pages={pages}
        notices={{
          p1: "Importing past conversations failed: permission missing.",
        }}
        action={noop}
      />,
    );

    expect(markup.match(/Importing past conversations failed/g)).toHaveLength(
      1,
    );
    expect(markup.indexOf("Shop Dhaka")).toBeLessThan(
      markup.indexOf("Importing past"),
    );
    expect(markup.indexOf("Importing past")).toBeLessThan(
      markup.indexOf("Shop Sylhet"),
    );
  });

  it("keeps the submit enabled when every Page is already connected, so they can be refreshed", () => {
    const markup = html([
      { pageId: "p1", name: "Shop Dhaka", connected: true },
    ]);

    expect(markup).not.toMatch(
      /<button[^>]*disabled=""[^>]*type="submit"|<button[^>]*type="submit"[^>]*disabled=""/,
    );
  });

  it("shows the reconnect warning under a Page whose token was rejected", () => {
    const markup = renderToStaticMarkup(
      <MetaPagePicker
        pages={pages}
        notices={{
          p1: connectionHealthNotice({
            tokenInvalidAt: "2026-11-01T00:00:00Z",
          })!,
        }}
        action={noop}
      />,
    );

    expect(markup.match(/Reconnect it to send and receive/g)).toHaveLength(1);
  });

  it("shows a connected Page's own action beside it, outside the connect form", () => {
    const markup = renderToStaticMarkup(
      <MetaPagePicker
        pages={pages}
        action={noop}
        rowActions={{ p1: <button type="button">Disconnect</button> }}
      />,
    );

    expect(markup).toContain("Disconnect");
    expect(markup.indexOf("Disconnect")).toBeGreaterThan(
      markup.indexOf("Shop Dhaka"),
    );
    expect(markup.indexOf("Disconnect")).toBeLessThan(
      markup.indexOf("Shop Sylhet"),
    );
    // The connect form is empty: its checkboxes and submit join it by id, so a row action never nests a form.
    expect(markup).toMatch(/<form id="[^"]+"[^>]*><\/form>/);
    const formId = markup.match(/<form id="([^"]+)"/)?.[1];
    const checkboxes = markup.match(/<input[^>]*type="checkbox"[^>]*>/g) ?? [];
    expect(checkboxes).toHaveLength(2);
    for (const box of checkboxes) expect(box).toContain(`form="${formId}"`);
  });
});

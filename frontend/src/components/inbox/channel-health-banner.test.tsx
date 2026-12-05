import { renderToStaticMarkup } from "react-dom/server";
import { describe, expect, it } from "vitest";
import type { ChannelHealth } from "@/lib/inbox/inbox-api";
import ChannelHealthBanner from "./channel-health-banner";

const render = (health: ChannelHealth, isAdmin: boolean) =>
  renderToStaticMarkup(
    <ChannelHealthBanner health={health} orgId="org-1" isAdmin={isAdmin} />,
  );

describe("ChannelHealthBanner", () => {
  it("renders nothing when the channel is fine", () => {
    expect(render("OK", true)).toBe("");
  });

  it("tells an admin to reconnect and links to the integrations page", () => {
    const html = render("RECONNECT_NEEDED", true);
    expect(html).toContain("This channel needs to be reconnected.");
    expect(html).toContain('href="/organizations/org-1/integrations"');
  });

  it("tells a non-admin the same without a link", () => {
    const html = render("RECONNECT_NEEDED", false);
    expect(html).toContain("Replies may fail until an admin reconnects it.");
    expect(html).not.toContain("href=");
  });

  it("is a polite status, never an alert", () => {
    for (const health of ["RECONNECT_NEEDED", "SUBSCRIPTION_FAILED"] as const) {
      const html = render(health, true);
      expect(html).toContain('role="status"');
      expect(html).not.toContain('role="alert"');
    }
  });

  it("warns about delayed delivery when the subscription failed", () => {
    expect(render("SUBSCRIPTION_FAILED", false)).toContain(
      "Live message delivery may be delayed on this channel.",
    );
    expect(render("SUBSCRIPTION_FAILED", true)).toContain("integrations");
  });
});

import Link from "next/link";
import type { ChannelHealth } from "@/lib/inbox-api";
import { channelHealthText } from "@/lib/inbox-view";
import { Alert } from "./ui/alert";

/**
 * Tells any member when the conversation's channel is broken. Only an admin can fix it, so only an admin gets
 * the link to the integrations page. Renders nothing while the channel is fine.
 */
export default function ChannelHealthBanner({
  health,
  orgId,
  isAdmin,
}: {
  health: ChannelHealth;
  orgId: string;
  isAdmin: boolean;
}) {
  const text = channelHealthText(health);
  if (!text) return null;
  // A standing notice, not an interruption: role="status" keeps it from being announced as an alert.
  return (
    <Alert
      tone={health === "RECONNECT_NEEDED" ? "danger" : "info"}
      role="status"
      className="mb-2"
    >
      {text}
      {isAdmin && (
        <>
          {" "}
          <Link
            href={`/organizations/${orgId}/integrations`}
            className="underline underline-offset-4"
          >
            Open integrations
          </Link>
        </>
      )}
    </Alert>
  );
}

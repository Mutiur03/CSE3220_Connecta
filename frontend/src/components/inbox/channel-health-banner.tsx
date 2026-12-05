import Link from "next/link";
import type { ChannelHealth } from "@/lib/inbox/inbox-api";
import { channelHealthText } from "@/lib/inbox/inbox-view";
import { Alert } from "../ui/alert";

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

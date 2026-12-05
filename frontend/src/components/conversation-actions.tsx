"use client";

import { useRouter } from "next/navigation";
import type { ConversationStatus } from "@/lib/inbox-api";
import { setConversationStatus, setReadState } from "@/lib/inbox-commands";
import { nextStatus } from "@/lib/inbox-view";
import OrgActionButton from "./org-action-button";

type Props = {
  orgId: string;
  conversationId: string;
  status: ConversationStatus;
};

/**
 * The thread header's "Mark unread" and "Close"/"Reopen". Both run over the live socket; the server tells every open
 * inbox (conversation.updated), which updates the badges. Mark unread then leaves the thread, the way a mail client
 * does, so opening it does not undo that.
 */
export default function ConversationActions({
  orgId,
  conversationId,
  status,
}: Props) {
  const router = useRouter();
  const closed = status === "CLOSED";
  return (
    <>
      <OrgActionButton
        action={async () => {
          const result = await setReadState(orgId, conversationId, true);
          if (!result.message) router.push(`/organizations/${orgId}/inbox`);
          return result;
        }}
        label="Mark unread"
        pendingLabel="Marking…"
      />
      {/* data-shortcut lets the E key press this button. */}
      <span data-shortcut="status" className="contents">
        <OrgActionButton
          key={status}
          action={() =>
            setConversationStatus(orgId, conversationId, nextStatus(status))
          }
          label={closed ? "Reopen" : "Close"}
          pendingLabel={closed ? "Reopening…" : "Closing…"}
        />
      </span>
    </>
  );
}

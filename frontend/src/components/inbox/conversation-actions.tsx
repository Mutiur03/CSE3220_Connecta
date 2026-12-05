"use client";

import { useRouter } from "next/navigation";
import type { ConversationStatus } from "@/lib/inbox/inbox-api";
import { setConversationStatus, setReadState } from "@/lib/inbox/inbox-commands";
import { nextStatus } from "@/lib/inbox/inbox-view";
import OrgActionButton from "../shared/org-action-button";

type Props = {
  orgId: string;
  conversationId: string;
  status: ConversationStatus;
};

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

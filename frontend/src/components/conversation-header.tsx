"use client";

import Link from "next/link";
import type { MemberAvailability } from "@/lib/assignment-api";
import { assigneeBadgeLabel } from "@/lib/assignment-view";
import type { ConversationDetail } from "@/lib/inbox-api";
import { INBOX_CHANNEL_LABELS, participantsLabel } from "@/lib/inbox-view";
import Avatar from "./avatar";
import CompactAssignment from "./compact-assignment";
import ConversationActions from "./conversation-actions";
import { useLiveConversation } from "./live-conversation";
import { Badge } from "./ui/badge";

type Props = {
  orgId: string;
  /** As the server read it; the live conversation replaces it once the thread is open. */
  conversation: ConversationDetail;
  backHref: string;
  /** Admin only: the team, for the assignee badge and the compact assignee select. Null otherwise. */
  members: MemberAvailability[] | null;
};

/** The thread header: who, where, status and assignee, and the actions. Follows the live conversation. */
export default function ConversationHeader({
  orgId,
  conversation: served,
  backHref,
  members,
}: Props) {
  const conversation = useLiveConversation() ?? served;
  const closed = conversation.status === "CLOSED";
  const customer = conversation.participants[0];

  return (
    <header className="flex flex-wrap items-center gap-x-3 gap-y-2 border-b border-line px-4 py-3">
      <Link
        href={backHref}
        className="inline-flex min-h-10 basis-full items-center text-sm text-secondary underline-offset-4 hover:text-primary hover:underline lg:hidden"
      >
        Back to inbox
      </Link>
      <div className="flex min-w-0 flex-1 basis-48 items-center gap-3">
        <Avatar
          name={customer?.displayName ?? null}
          src={customer?.avatarUrl ?? null}
        />
        <div className="flex min-w-0 flex-col">
          <h1 className="truncate text-title font-semibold">
            {participantsLabel(conversation.participants)}
          </h1>
          <p
            aria-live="polite"
            className="flex flex-wrap items-center gap-x-2 gap-y-1"
          >
            <Badge>{INBOX_CHANNEL_LABELS[conversation.channel]}</Badge>
            <Badge tone={closed ? "neutral" : "accent"}>
              {closed ? "Closed" : "Open"}
            </Badge>
            <Badge>
              {conversation.assignee
                ? assigneeBadgeLabel(conversation.assignee, members)
                : "Unassigned"}
            </Badge>
          </p>
        </div>
      </div>
      {members && (
        <CompactAssignment
          orgId={orgId}
          conversationId={conversation.id}
          currentId={conversation.assignee?.membershipId ?? null}
          members={members}
        />
      )}
      <ConversationActions
        orgId={orgId}
        conversationId={conversation.id}
        status={conversation.status}
      />
    </header>
  );
}

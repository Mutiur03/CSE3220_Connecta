"use client";

import { useEffect } from "react";
import { setReadState } from "@/lib/inbox/inbox-commands";
import { useLiveConversation } from "./live-conversation";

type Props = { orgId: string; conversationId: string; unread: boolean };

export default function MarkReadOnOpen({
  orgId,
  conversationId,
  unread: served,
}: Props) {
  const unread = useLiveConversation()?.unread ?? served;
  useEffect(() => {
    if (!unread) return;
    void setReadState(orgId, conversationId, false);
  }, [orgId, conversationId, unread]);
  return null;
}

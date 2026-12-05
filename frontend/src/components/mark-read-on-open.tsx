"use client";

import { useEffect } from "react";
import { setReadState } from "@/lib/inbox-commands";
import { useLiveConversation } from "./live-conversation";

type Props = { orgId: string; conversationId: string; unread: boolean };

/**
 * Renders nothing. While a conversation is open and reads as unread (on open, or when a new customer message
 * arrives during the visit), it marks it read over the live socket. The server then tells every open inbox
 * (conversation.updated), so the dot and the tab title count go.
 */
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

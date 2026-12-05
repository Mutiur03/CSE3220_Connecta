"use client";

import { useRouter } from "next/navigation";
import {
  createContext,
  useContext,
  useEffect,
  useState,
  type ComponentProps,
  type ReactNode,
} from "react";
import type { ConversationDetail } from "@/lib/inbox-api";
import { getConversation } from "@/lib/inbox-commands";
import { coalesce, isRelevant, REFRESH_DEBOUNCE_MS } from "@/lib/realtime";
import { subscribeRealtime } from "@/lib/realtime-hub";
import ChannelHealthBanner from "./channel-health-banner";
import ContactDetailsPane from "./contact-details-pane";

const LiveConversationContext = createContext<ConversationDetail | null>(null);

/** The open conversation as last read, or null outside a thread page. */
export const useLiveConversation = () => useContext(LiveConversationContext);

/**
 * Holds the open conversation (name, status, assignee, reply window, channel health) as the server rendered it on
 * load, then keeps it current in the browser: an event about this conversation (a new message, a name, an
 * assignment, a status or read state change) or a reconnect reads it again over the socket, coalesced.
 */
export function LiveConversationProvider({
  orgId,
  conversation,
  children,
}: {
  orgId: string;
  conversation: ConversationDetail;
  children: ReactNode;
}) {
  const router = useRouter();
  const [live, setLive] = useState(conversation);
  const [served, setServed] = useState(conversation);
  if (served !== conversation) {
    setServed(conversation);
    setLive(conversation);
  }
  const conversationId = conversation.id;

  useEffect(() => {
    let active = true;
    const reload = coalesce(() => {
      void getConversation(orgId, conversationId).then(
        (next) => {
          if (active) setLive(next);
        },
        // Kept as it was; the next event or reconnect asks again.
        () => {},
      );
    }, REFRESH_DEBOUNCE_MS);
    const stop = subscribeRealtime(orgId, {
      onUnauthorized: () => router.refresh(),
      onEvent: (event) => {
        if (isRelevant(event, conversationId)) reload.call();
      },
      onReconnect: reload.call,
    });
    return () => {
      active = false;
      stop();
      reload.cancel();
    };
  }, [orgId, conversationId, router]);

  return (
    <LiveConversationContext.Provider value={live}>
      {children}
    </LiveConversationContext.Provider>
  );
}

/** The details pane, showing the live conversation. */
export function LiveContactDetails(
  props: ComponentProps<typeof ContactDetailsPane>,
) {
  return (
    <ContactDetailsPane
      {...props}
      conversation={useLiveConversation() ?? props.conversation}
    />
  );
}

/** The channel health notice, following the live conversation. */
export function LiveChannelHealth(
  props: ComponentProps<typeof ChannelHealthBanner>,
) {
  const live = useLiveConversation();
  return (
    <ChannelHealthBanner
      {...props}
      health={live?.channelHealth ?? props.health}
    />
  );
}

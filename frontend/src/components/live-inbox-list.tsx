"use client";

import { useRouter } from "next/navigation";
import { useEffect, useState, type ComponentProps } from "react";
import { countUnassigned, listConversations } from "@/lib/inbox-commands";
import {
  coalesce,
  isReply,
  REFRESH_DEBOUNCE_MS,
  type RealtimeEvent,
} from "@/lib/realtime";
import { subscribeRealtime } from "@/lib/realtime-hub";
import InboxListPane from "./inbox-list-pane";

type Props = ComponentProps<typeof InboxListPane>;

/** A status move only changes a message's tick, which the list does not show. */
const changesTheList = (event: RealtimeEvent) =>
  !isReply(event) && event.type !== "message.status";

/**
 * The inbox list as the server rendered it on load, then kept current in the browser: a live event that can change
 * the rows (a new message, an assignment, a status or read state change, a history import) asks for the same page
 * again over the socket, coalesced, and so does a reconnect. A navigation (new filters or page) starts from the
 * server's new rows.
 */
export default function LiveInboxList(props: Props) {
  const { orgId, filters, page, conversations, unassignedCount, now } = props;
  const router = useRouter();
  const [live, setLive] = useState({ conversations, unassignedCount, now });
  // New rows from the server (a navigation) replace what the socket fetched for the old ones.
  const [served, setServed] = useState(conversations);
  if (served !== conversations) {
    setServed(conversations);
    setLive({ conversations, unassignedCount, now });
  }

  useEffect(() => {
    let active = true;
    const reload = coalesce(() => {
      void Promise.all([
        listConversations(orgId, filters, page, conversations.size),
        countUnassigned(orgId, filters).catch(() => null),
      ]).then(
        ([rows, unassigned]) => {
          if (active)
            setLive({
              conversations: rows,
              unassignedCount: unassigned,
              now: new Date(),
            });
        },
        // The rows stay as they were; the next event or reconnect asks again.
        () => {},
      );
    }, REFRESH_DEBOUNCE_MS);
    const stop = subscribeRealtime(orgId, {
      // An expired session: a server render sends the page through the session refresh.
      onUnauthorized: () => router.refresh(),
      onEvent: (event) => {
        if (changesTheList(event)) reload.call();
      },
      onReconnect: reload.call,
    });
    return () => {
      active = false;
      stop();
      reload.cancel();
    };
  }, [orgId, filters, page, conversations.size, router]);

  return <InboxListPane {...props} {...live} />;
}

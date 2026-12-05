"use client";

import { useRouter } from "next/navigation";
import { useEffect, useState, type ComponentProps } from "react";
import { countUnassigned, listConversations } from "@/lib/inbox/inbox-commands";
import {
  coalesce,
  isReply,
  REFRESH_DEBOUNCE_MS,
  type RealtimeEvent,
} from "@/lib/realtime/realtime";
import { subscribeRealtime } from "@/lib/realtime/realtime-hub";
import InboxListPane from "./inbox-list-pane";

type Props = ComponentProps<typeof InboxListPane>;

const changesTheList = (event: RealtimeEvent) =>
  !isReply(event) && event.type !== "message.status";

export default function LiveInboxList(props: Props) {
  const { orgId, filters, page, conversations, unassignedCount, now } = props;
  const router = useRouter();
  const [live, setLive] = useState({ conversations, unassignedCount, now });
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
        () => {},
      );
    }, REFRESH_DEBOUNCE_MS);
    const stop = subscribeRealtime(orgId, {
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

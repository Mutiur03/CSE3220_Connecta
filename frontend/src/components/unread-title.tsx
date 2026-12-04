"use client";

import { usePathname } from "next/navigation";
import { useEffect, useState } from "react";
import { unreadCountAction } from "@/lib/inbox-actions";
import { selectCurrentOrganization } from "@/lib/current-org";
import { subscribeRealtime } from "@/lib/realtime-hub";
import {
  affectsUnreadCount,
  READ_STATE_EVENT,
  withUnreadCount,
} from "@/lib/unread-title";

/**
 * Renders nothing. Puts the current organization's unread count in the tab title, "(3) Inbox · Connecta",
 * the way a chat app does. The count is read on arrival, on every route change, when a live message event
 * arrives, when this tab marks a conversation read, and when the tab becomes visible again.
 */
export default function UnreadTitle({
  organizations,
  remembered,
}: {
  organizations: { id: string }[];
  remembered?: string;
}) {
  const pathname = usePathname();
  const orgId = selectCurrentOrganization(
    organizations,
    pathname,
    remembered,
  )?.id;
  const [count, setCount] = useState(0);

  useEffect(() => {
    if (!orgId) return;
    let active = true;
    const load = () =>
      void unreadCountAction(orgId).then((next) => {
        if (active && next !== null) setCount(next);
      });
    load();
    const onVisible = () => {
      if (document.visibilityState === "visible") load();
    };
    window.addEventListener(READ_STATE_EVENT, load);
    document.addEventListener("visibilitychange", onVisible);
    const stop = subscribeRealtime(orgId, {
      onEvent: (event) => {
        if (affectsUnreadCount(event)) load();
      },
      onReconnect: load,
    });
    return () => {
      active = false;
      window.removeEventListener(READ_STATE_EVENT, load);
      document.removeEventListener("visibilitychange", onVisible);
      stop();
    };
  }, [orgId, pathname]);

  const shown = orgId ? count : 0;
  useEffect(() => {
    // Next rewrites the title on every navigation, so the prefix is reapplied whenever it changes.
    const apply = () => {
      const next = withUnreadCount(document.title, shown);
      if (next !== document.title) document.title = next;
    };
    apply();
    const observer = new MutationObserver(apply);
    observer.observe(document.head, {
      childList: true,
      subtree: true,
      characterData: true,
    });
    return () => {
      observer.disconnect();
      document.title = withUnreadCount(document.title, 0);
    };
  }, [shown]);

  return null;
}

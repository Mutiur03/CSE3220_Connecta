"use client";

import { usePathname } from "next/navigation";
import { useEffect, useState } from "react";
import { fetchUnreadCount } from "@/lib/inbox-commands";
import { selectCurrentOrganization } from "@/lib/current-org";
import { subscribeRealtime } from "@/lib/realtime-hub";
import { affectsUnreadCount, withUnreadCount } from "@/lib/unread-title";

/**
 * Renders nothing. Puts the current organization's unread count in the tab title, "(3) Inbox · Connecta",
 * the way a chat app does. The count is asked over the live socket on arrival, on every route change, when a live
 * event can change it (a customer message, a read state or status change), and when the tab is shown again.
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
      void fetchUnreadCount(orgId).then((next) => {
        if (active && next !== null) setCount(next);
      });
    load();
    const onVisible = () => {
      if (document.visibilityState === "visible") load();
    };
    document.addEventListener("visibilitychange", onVisible);
    const stop = subscribeRealtime(orgId, {
      onEvent: (event) => {
        if (affectsUnreadCount(event)) load();
      },
      onReconnect: load,
    });
    return () => {
      active = false;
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

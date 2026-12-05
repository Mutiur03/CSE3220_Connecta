"use client";

import { usePathname } from "next/navigation";
import { useEffect, useState } from "react";
import { fetchUnreadCount } from "@/lib/inbox/inbox-commands";
import { selectCurrentOrganization } from "@/lib/org/current-org";
import { subscribeRealtime } from "@/lib/realtime/realtime-hub";
import { affectsUnreadCount, withUnreadCount } from "@/lib/inbox/unread-title";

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

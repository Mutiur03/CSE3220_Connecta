"use client";

import { useEffect, useRef, useState } from "react";
import type { Message } from "@/lib/inbox-api";
import { statusAnnouncement } from "./message-status";

/**
 * Renders nothing visible. When the server re-renders the thread and an outbound message has a new status,
 * says so in a polite live region (never an alert: nothing here needs interrupting).
 */
export default function MessageStatusAnnouncer({
  messages,
}: {
  messages: Message[];
}) {
  const known = useRef<Map<string, string> | null>(null);
  const [announcement, setAnnouncement] = useState("");

  useEffect(() => {
    const previous = known.current;
    known.current = new Map(messages.map((m) => [m.id, m.status ?? "SENT"]));
    if (!previous) return;
    const changed = messages
      .filter(
        (m) =>
          m.direction === "OUTBOUND" &&
          previous.has(m.id) &&
          previous.get(m.id) !== (m.status ?? "SENT"),
      )
      .map((m) => statusAnnouncement(m.status ?? "SENT", m.failureReason))
      .filter((text): text is string => text !== null);
    if (changed.length > 0) setAnnouncement(changed[0]);
  }, [messages]);

  return (
    <p role="status" aria-live="polite" className="sr-only">
      {announcement}
    </p>
  );
}

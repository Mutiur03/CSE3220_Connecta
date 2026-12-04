"use client";

import {
  createContext,
  useCallback,
  useContext,
  useEffect,
  useMemo,
  useState,
  type ComponentProps,
  type ReactNode,
} from "react";
import { useRouter } from "next/navigation";
import type { Message } from "@/lib/inbox-api";
import type { RealtimeEvent } from "@/lib/realtime";
import { subscribeRealtime } from "@/lib/realtime-hub";
import { applyThreadEvents } from "@/lib/status-patch";
import {
  isWaiting,
  unmatchedReplies,
  withoutExpired,
  type PendingReply,
} from "@/lib/pending-replies";
import MessageList from "./message-list";

/**
 * Shows a reply in the thread; the returned id is passed to `drop` if the server refuses it, or to `settle` once
 * its send succeeded (from then on it may expire if the list never shows it).
 */
type PendingReplies = {
  add: (text: string) => string;
  settle: (id: string) => void;
  drop: (id: string) => void;
};

type Thread = { shown: Message[]; replies: PendingReplies | null };

const ThreadContext = createContext<Thread | null>(null);

/** Null outside a thread or on an older page of history, where a new reply does not belong. */
export const usePendingReplies = (): PendingReplies | null =>
  useContext(ThreadContext)?.replies ?? null;

type Sender = { id: string; name: string };

/** How long a queued or sending message waits before the thread is fetched again. */
const RECHECK_MS = 1500;

/** The socket events kept to apply over a fetched list; the oldest are dropped past this. */
const MAX_EVENTS = 100;

const queuedReply = (reply: PendingReply, sender: Sender): Message => ({
  id: reply.id,
  direction: "OUTBOUND",
  text: reply.text,
  sentAt: new Date(reply.at).toISOString(),
  senderId: sender.id,
  senderName: sender.name,
  status: "QUEUED",
  attachments: [],
});

/**
 * Holds the thread (newest first) so the reply box can show a queued message at once. The reply stays until the
 * server's own list holds the real message, so nothing blinks between the send and the next fetch.
 */
export default function OptimisticThread({
  orgId,
  conversationId,
  messages,
  live,
  sender,
  children,
}: {
  orgId: string;
  conversationId: string;
  messages: Message[];
  /** False on an older page of history, where a new reply does not belong. */
  live: boolean;
  /** The agent sending, so a queued reply sits in their own group instead of "Sent outside Connecta". */
  sender: Sender;
  children: ReactNode;
}) {
  const [pending, setPending] = useState<PendingReply[]>([]);
  const add = useCallback((text: string) => {
    const id = `pending-${crypto.randomUUID()}`;
    setPending((current) => [...current, { id, text, at: Date.now() }]);
    return id;
  }, []);
  const settle = useCallback(
    (id: string) =>
      setPending((current) =>
        current.map((r) => (r.id === id ? { ...r, settledAt: Date.now() } : r)),
      ),
    [],
  );
  const drop = useCallback(
    (id: string) => setPending((current) => current.filter((r) => r.id !== id)),
    [],
  );

  // What the socket says about this thread (our replies, status moves) is applied over whatever list was fetched last.
  // Applying an event twice, or over a newer list, changes nothing: it only ever moves a message forward.
  const [events, setEvents] = useState<RealtimeEvent[]>([]);
  useEffect(
    () =>
      subscribeRealtime(orgId, {
        onEvent: (event) => {
          if (event.conversationId !== conversationId) return;
          const ours =
            event.type === "message.status" ||
            (event.type === "message.created" &&
              event.message?.direction === "OUTBOUND");
          if (ours)
            setEvents((current) => [...current, event].slice(-MAX_EVENTS));
        },
      }),
    [orgId, conversationId],
  );
  const patched = useMemo(
    () => applyThreadEvents(messages, events),
    [messages, events],
  );

  const unmatched = useMemo(
    () => unmatchedReplies(pending, patched),
    [pending, patched],
  );
  const shown = useMemo(
    () => [
      ...unmatched.map((reply) => queuedReply(reply, sender)).reverse(),
      ...patched,
    ],
    [unmatched, patched, sender],
  );

  // A send's own re-render can land after the worker finished and show an old QUEUED; look again until nothing waits.
  const router = useRouter();
  const waiting =
    unmatched.length > 0 ||
    patched.some((m) => m.status === "QUEUED" || m.status === "SENDING");
  useEffect(() => {
    if (!waiting) return;
    const timer = setTimeout(() => {
      const now = Date.now();
      setPending((current) => withoutExpired(current, now));
      router.refresh();
    }, RECHECK_MS);
    return () => clearTimeout(timer);
  }, [waiting, patched, router]);

  // Replies still waiting for their send exist only in this page: leaving loses them, so the browser asks first.
  const sending = pending.some(isWaiting);
  useEffect(() => {
    if (!sending) return;
    const guard = (event: BeforeUnloadEvent) => event.preventDefault();
    window.addEventListener("beforeunload", guard);
    return () => window.removeEventListener("beforeunload", guard);
  }, [sending]);

  const replies = useMemo(
    () => (live ? { add, settle, drop } : null),
    [live, add, settle, drop],
  );
  const value = useMemo(() => ({ shown, replies }), [shown, replies]);
  return (
    <ThreadContext.Provider value={value}>{children}</ThreadContext.Provider>
  );
}

/** The thread as the provider holds it, with any reply that is still on its way. */
export function ThreadMessages(
  props: Omit<ComponentProps<typeof MessageList>, "messages">,
) {
  const thread = useContext(ThreadContext);
  return <MessageList {...props} messages={thread?.shown ?? []} />;
}

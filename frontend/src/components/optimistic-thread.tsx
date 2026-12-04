"use client";

import {
  createContext,
  useCallback,
  useContext,
  useEffect,
  useMemo,
  useRef,
  useState,
  type ComponentProps,
  type ReactNode,
} from "react";
import { useRouter } from "next/navigation";
import {
  addToOutbox,
  loadOutbox,
  outboxKey,
  removeFromOutbox,
} from "@/lib/outbox";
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

/** Replies found in the outbox after a reload that the server does not hold; the composer sends them again in order. */
type Resumed = { id: string; text: string };

type Thread = {
  shown: Message[];
  replies: PendingReplies | null;
  resumed: Resumed[];
};

const ThreadContext = createContext<Thread | null>(null);

/** Null outside a thread or on an older page of history, where a new reply does not belong. */
export const usePendingReplies = (): PendingReplies | null =>
  useContext(ThreadContext)?.replies ?? null;

/** The replies to send again after a reload; empty until the outbox was read. */
export const useResumedReplies = (): Resumed[] =>
  useContext(ThreadContext)?.resumed ?? [];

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
  const outbox = outboxKey(orgId, conversationId);
  const add = useCallback(
    (text: string) => {
      const id = `pending-${crypto.randomUUID()}`;
      const at = Date.now();
      addToOutbox(outbox, { id, text, at });
      setPending((current) => [...current, { id, text, at }]);
      return id;
    },
    [outbox],
  );
  const settle = useCallback(
    (id: string) => {
      removeFromOutbox(outbox, [id]);
      setPending((current) =>
        current.map((r) => (r.id === id ? { ...r, settledAt: Date.now() } : r)),
      );
    },
    [outbox],
  );
  const drop = useCallback(
    (id: string) => {
      removeFromOutbox(outbox, [id]);
      setPending((current) => current.filter((r) => r.id !== id));
    },
    [outbox],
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

  // After a reload: what the outbox holds and the server's list already has was sent (never resend it); the rest
  // is shown as queued again and handed to the composer. Read once per thread (the ref also covers strict mode).
  const [resumed, setResumed] = useState<Resumed[]>([]);
  const resumeRead = useRef(false);
  useEffect(() => {
    if (!live || resumeRead.current) return;
    resumeRead.current = true;
    const saved = loadOutbox(outbox);
    const unsent = unmatchedReplies(saved, messages);
    const kept = new Set(unsent.map((e) => e.id));
    removeFromOutbox(
      outbox,
      saved.filter((e) => !kept.has(e.id)).map((e) => e.id),
    );
    if (!unsent.length) return;
    // localStorage cannot be read while rendering (the server render has none), so it is read here, once.
    /* eslint-disable react-hooks/set-state-in-effect */
    setPending((current) => [...unsent, ...current]);
    setResumed(unsent.map(({ id, text }) => ({ id, text })));
    /* eslint-enable react-hooks/set-state-in-effect */
  }, [live, outbox, messages]);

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
  const value = useMemo(
    () => ({ shown, replies, resumed }),
    [shown, replies, resumed],
  );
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

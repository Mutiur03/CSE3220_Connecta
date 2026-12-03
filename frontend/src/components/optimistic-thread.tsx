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
import {
  PENDING_EXPIRES_MS,
  unmatchedReplies,
  type PendingReply,
} from "@/lib/pending-replies";
import MessageList from "./message-list";

/** Shows a reply in the thread; the returned id is passed to `drop` if the server refuses it. */
type PendingReplies = {
  add: (text: string) => string;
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
  messages,
  live,
  sender,
  children,
}: {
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
  const drop = useCallback(
    (id: string) => setPending((current) => current.filter((r) => r.id !== id)),
    [],
  );

  const unmatched = useMemo(
    () => unmatchedReplies(pending, messages),
    [pending, messages],
  );
  const shown = useMemo(
    () => [
      ...unmatched.map((reply) => queuedReply(reply, sender)).reverse(),
      ...messages,
    ],
    [unmatched, messages, sender],
  );

  // A send's own re-render can land after the worker finished and show an old QUEUED; look again until nothing waits.
  const router = useRouter();
  const waiting =
    unmatched.length > 0 ||
    messages.some((m) => m.status === "QUEUED" || m.status === "SENDING");
  useEffect(() => {
    if (!waiting) return;
    const timer = setTimeout(() => {
      const now = Date.now();
      setPending((current) =>
        current.filter((r) => now - r.at < PENDING_EXPIRES_MS),
      );
      router.refresh();
    }, RECHECK_MS);
    return () => clearTimeout(timer);
  }, [waiting, messages, router]);

  const replies = useMemo(
    () => (live ? { add, drop } : null),
    [live, add, drop],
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

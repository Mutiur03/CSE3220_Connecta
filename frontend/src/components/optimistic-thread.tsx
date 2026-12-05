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
import {
  addToOutbox,
  loadOutbox,
  outboxKey,
  removeFromOutbox,
} from "@/lib/outbox";
import { withAttachments, type Message } from "@/lib/inbox-api";
import { listMessages } from "@/lib/inbox-commands";
import { MESSAGES_PAGE_SIZE } from "@/lib/inbox-view";
import {
  coalesce,
  REFRESH_DEBOUNCE_MS,
  type RealtimeEvent,
} from "@/lib/realtime";
import { subscribeRealtime } from "@/lib/realtime-hub";
import { sendQueueFor } from "@/lib/send-queues";
import { applyThreadEvents } from "@/lib/status-patch";
import {
  isWaiting,
  unmatchedReplies,
  withoutExpired,
  type PendingReply,
} from "@/lib/pending-replies";
import type { OrgActionState } from "@/lib/org-actions";
import MessageList from "./message-list";

/** Shows a reply in the thread while its send is on its way. */
type PendingReplies = {
  /**
   * Shows the reply at once and sends it over the live socket. `onRefused` is called with a short reason if it
   * will not be sent (refused, or no answer after every attempt); the reply is then taken off the thread.
   * With `uploadId` the reply is that slot's file and `text` is only what the thread shows meanwhile.
   */
  add: (
    text: string,
    onRefused?: (reason: string) => void,
    uploadId?: string,
  ) => string;
};

type Thread = {
  orgId: string;
  conversationId: string;
  shown: Message[];
  replies: PendingReplies;
  /** Sends a message's text again as a new reply, through the same send queue. */
  resend: NonNullable<ComponentProps<typeof MessageList>["resend"]>;
};

const ThreadContext = createContext<Thread | null>(null);

/** Null outside a thread. */
export const usePendingReplies = (): PendingReplies | null =>
  useContext(ThreadContext)?.replies ?? null;

/** The organization and conversation of the thread around a component, or null outside one. */
export function useThreadTarget() {
  const thread = useContext(ThreadContext);
  const orgId = thread?.orgId;
  const conversationId = thread?.conversationId;
  return useMemo(
    () => (orgId && conversationId ? { orgId, conversationId } : null),
    [orgId, conversationId],
  );
}

type Sender = { id: string; name: string };

/** How often an unmatched reply is checked for expiry. */
const EXPIRY_CHECK_MS = 1500;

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
  /** False on an older page of history: a reply is still sent, but only the newest page shows it on its way. */
  live: boolean;
  /** The agent sending, so a queued reply sits in their own group instead of "Sent outside Connecta". */
  sender: Sender;
  children: ReactNode;
}) {
  const [pending, setPending] = useState<PendingReply[]>([]);
  // The page as the server rendered it, then as the socket last read it again; a navigation starts from the server.
  const [base, setBase] = useState(messages);
  const [served, setServed] = useState(messages);
  if (served !== messages) {
    setServed(messages);
    setBase(messages);
  }
  const outbox = outboxKey(orgId, conversationId);
  // The reply's id doubles as its client message id: the server answers a repeat of it with the stored reply.
  const refused = useRef(new Map<string, (reason: string) => void>());
  const add = useCallback(
    (text: string, onRefused?: (reason: string) => void, uploadId?: string) => {
      const id = `pending-${crypto.randomUUID()}`;
      const at = Date.now();
      // A file's slot expires in minutes and is gone after a reload, so only text is kept for a resend.
      if (!uploadId) addToOutbox(outbox, { id, text, at });
      if (onRefused) refused.current.set(id, onRefused);
      setPending((current) => [...current, { id, text, at }]);
      sendQueueFor(orgId).enqueue({
        clientMessageId: id,
        conversationId,
        text,
        uploadId,
      });
      return id;
    },
    [outbox, orgId, conversationId],
  );

  // What the socket says about this thread (our replies, status moves) is applied over whatever list was fetched last.
  // Applying an event twice, or over a newer list, changes nothing: it only ever moves a message forward.
  const [events, setEvents] = useState<RealtimeEvent[]>([]);
  const record = useCallback(
    (event: RealtimeEvent) =>
      setEvents((current) => [...current, event].slice(-MAX_EVENTS)),
    [],
  );

  // The answers of the send queue for this conversation: an acknowledged reply is shown from the server copy
  // (QUEUED) right away and then moves with the status events; a refused one leaves the thread.
  useEffect(
    () =>
      sendQueueFor(orgId).listen(conversationId, {
        onAck: (job, message) => {
          if (message)
            record({
              type: "message.created",
              conversationId,
              messageId: message.id,
              channel: "",
              direction: "OUTBOUND",
              newConversation: false,
              message,
            });
          setPending((current) =>
            current.map((r) =>
              r.id === job.clientMessageId
                ? { ...r, settledAt: Date.now(), messageId: message?.id }
                : r,
            ),
          );
          refused.current.delete(job.clientMessageId);
        },
        onFailed: (job, reason) => {
          setPending((current) =>
            current.filter((r) => r.id !== job.clientMessageId),
          );
          refused.current.get(job.clientMessageId)?.(reason);
          refused.current.delete(job.clientMessageId);
        },
      }),
    [orgId, conversationId, record],
  );

  // A new message carries itself and a status move names its message: both are applied in place. Anything else
  // about the thread (an attachment copy is ready, a history import, a reconnect) reads the newest page again over
  // the socket. An older page of history never changes, so it reads nothing.
  useEffect(() => {
    let active = true;
    const reload = coalesce(() => {
      if (!live) return;
      void listMessages(orgId, conversationId, 0, MESSAGES_PAGE_SIZE).then(
        (page) => {
          if (active) setBase(page.content);
        },
        () => {},
      );
    }, REFRESH_DEBOUNCE_MS);
    const stop = subscribeRealtime(orgId, {
      onEvent: (event) => {
        if (event.type === "inbox.refresh") return reload.call();
        if (event.conversationId !== conversationId) return;
        if (event.type === "message.status") return record(event);
        if (event.type === "message.created" && event.message)
          return record({
            ...event,
            message: withAttachments(orgId)(event.message),
          });
        if (
          event.type === "message.created" ||
          event.type === "participant.updated"
        )
          reload.call();
      },
      onReconnect: reload.call,
    });
    return () => {
      active = false;
      stop();
      reload.cancel();
    };
  }, [live, orgId, conversationId, record]);
  const patched = useMemo(
    () => applyThreadEvents(base, events),
    [base, events],
  );

  // After a reload: what the outbox holds and the server list already has was sent (never resend it); the rest
  // is shown as queued again and goes back on the send queue in its saved order (the queue ignores an id it already
  // holds, and the server answers a repeated id with the stored reply). Read once per thread (the ref also covers
  // strict mode).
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
    /* eslint-enable react-hooks/set-state-in-effect */
    for (const { id, text } of unsent)
      sendQueueFor(orgId).enqueue({
        clientMessageId: id,
        conversationId,
        text,
      });
  }, [live, outbox, messages, orgId, conversationId]);

  const unmatched = useMemo(
    () => unmatchedReplies(pending, patched),
    [pending, patched],
  );
  const shown = useMemo(
    () =>
      live
        ? [
            ...unmatched.map((reply) => queuedReply(reply, sender)).reverse(),
            ...patched,
          ]
        : patched,
    [live, unmatched, patched, sender],
  );

  // A reply the list never shows expires. No refetch here: the socket pushes the saved message and every status
  // move (applied above), and a reconnect reads the page once, so nothing needs polling.
  useEffect(() => {
    if (unmatched.length === 0) return;
    const timer = setTimeout(() => {
      const now = Date.now();
      setPending((current) => withoutExpired(current, now));
    }, EXPIRY_CHECK_MS);
    return () => clearTimeout(timer);
  }, [unmatched]);

  // Replies still waiting for their send exist only in this page: leaving loses them, so the browser asks first.
  const sending = pending.some(isWaiting);
  useEffect(() => {
    if (!sending) return;
    const guard = (event: BeforeUnloadEvent) => event.preventDefault();
    window.addEventListener("beforeunload", guard);
    return () => window.removeEventListener("beforeunload", guard);
  }, [sending]);

  const replies = useMemo(() => ({ add }), [add]);
  // The arguments after the text are the form action's own; a resend needs neither.
  const resend = useCallback(
    async (text: string): Promise<OrgActionState> => {
      add(text);
      return {};
    },
    [add],
  );
  const value = useMemo(
    () => ({ orgId, conversationId, shown, replies, resend }),
    [orgId, conversationId, shown, replies, resend],
  );
  return (
    <ThreadContext.Provider value={value}>{children}</ThreadContext.Provider>
  );
}

/** The thread as the provider holds it, with any reply that is still on its way. */
export function ThreadMessages(
  props: Omit<ComponentProps<typeof MessageList>, "messages" | "resend">,
) {
  const thread = useContext(ThreadContext);
  // A resend goes over the socket like any reply.
  return (
    <MessageList
      {...props}
      resend={thread?.resend}
      messages={thread?.shown ?? []}
    />
  );
}

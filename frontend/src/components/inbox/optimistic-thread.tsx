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
} from "@/lib/inbox/outbox";
import { withAttachments, type Message } from "@/lib/inbox/inbox-api";
import { listMessages } from "@/lib/inbox/inbox-commands";
import { MESSAGES_PAGE_SIZE } from "@/lib/inbox/inbox-view";
import {
  coalesce,
  REFRESH_DEBOUNCE_MS,
  type RealtimeEvent,
} from "@/lib/realtime/realtime";
import { subscribeRealtime } from "@/lib/realtime/realtime-hub";
import { sendQueueFor } from "@/lib/inbox/send-queues";
import { applyThreadEvents } from "@/lib/inbox/status-patch";
import {
  isWaiting,
  unmatchedReplies,
  withoutExpired,
  type PendingReply,
} from "@/lib/inbox/pending-replies";
import type { OrgActionState } from "@/lib/org/org-actions";
import MessageList from "./message-list";

type PendingReplies = {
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
  resend: NonNullable<ComponentProps<typeof MessageList>["resend"]>;
};

const ThreadContext = createContext<Thread | null>(null);

export const usePendingReplies = (): PendingReplies | null =>
  useContext(ThreadContext)?.replies ?? null;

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

const EXPIRY_CHECK_MS = 1500;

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
  live: boolean;
  sender: Sender;
  children: ReactNode;
}) {
  const [pending, setPending] = useState<PendingReply[]>([]);
  const [base, setBase] = useState(messages);
  const [served, setServed] = useState(messages);
  if (served !== messages) {
    setServed(messages);
    setBase(messages);
  }
  const outbox = outboxKey(orgId, conversationId);
  const refused = useRef(new Map<string, (reason: string) => void>());
  const add = useCallback(
    (text: string, onRefused?: (reason: string) => void, uploadId?: string) => {
      const id = `pending-${crypto.randomUUID()}`;
      const at = Date.now();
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

  const [events, setEvents] = useState<RealtimeEvent[]>([]);
  const record = useCallback(
    (event: RealtimeEvent) =>
      setEvents((current) => [...current, event].slice(-MAX_EVENTS)),
    [],
  );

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

  useEffect(() => {
    if (unmatched.length === 0) return;
    const timer = setTimeout(() => {
      const now = Date.now();
      setPending((current) => withoutExpired(current, now));
    }, EXPIRY_CHECK_MS);
    return () => clearTimeout(timer);
  }, [unmatched]);

  const sending = pending.some(isWaiting);
  useEffect(() => {
    if (!sending) return;
    const guard = (event: BeforeUnloadEvent) => event.preventDefault();
    window.addEventListener("beforeunload", guard);
    return () => window.removeEventListener("beforeunload", guard);
  }, [sending]);

  const replies = useMemo(() => ({ add }), [add]);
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

export function ThreadMessages(
  props: Omit<ComponentProps<typeof MessageList>, "messages" | "resend">,
) {
  const thread = useContext(ThreadContext);
  return (
    <MessageList
      {...props}
      resend={thread?.resend}
      messages={thread?.shown ?? []}
    />
  );
}

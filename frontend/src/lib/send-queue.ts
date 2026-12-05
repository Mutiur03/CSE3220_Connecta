// The browser side of sending a text reply over the live socket (backend protocol: README "Realtime").
// Pure logic, no React: the transport, the clock and the storage are injected so it is testable with fakes.
//
// One reply per conversation is unacknowledged at a time, the rest wait their turn, so replies leave in the order
// they were typed. A reply keeps its client message id for every attempt, and the server answers a repeated id with
// the reply it already stored, so resending after a lost answer or a reconnect never sends it twice.

import type { Message } from "./inbox-api";
import type { RealtimeEvent } from "./realtime";

export type SendJob = {
  /** The id the reply keeps for every attempt (also its outbox id). */
  clientMessageId: string;
  conversationId: string;
  text: string;
  /** Sends the file put into this upload slot instead of the text (see uploadAttachment). */
  uploadId?: string;
};

export type SendListener = {
  /** The server stored the reply (QUEUED); `message` is it, or null when the answer carried none. */
  onAck: (job: SendJob, message: Message | null) => void;
  /** The reply will not be sent: it was refused, or no answer came after every attempt. */
  onFailed: (job: SendJob, reason: string) => void;
};

export type SendQueueOptions = {
  /** Writes one text frame; false when no connection is open (the reply then waits for the next open). */
  transmit: (frame: string) => boolean;
  /** Forgets a finished reply in storage (the outbox), so a reload does not send it again. */
  forget: (job: SendJob) => void;
  /** Called when the queue gets work or runs dry, so the caller can keep the socket joined only while needed. */
  onBusyChange?: (busy: boolean) => void;
  setTimer?: (fn: () => void, ms: number) => unknown;
  clearTimer?: (handle: unknown) => void;
  ackTimeoutMs?: number;
  maxAttempts?: number;
};

export const ACK_TIMEOUT_MS = 8_000;
export const MAX_SEND_ATTEMPTS = 5;
const RETRY_BASE_MS = 1_000;
const RETRY_CAP_MS = 15_000;
const MS_PER_SECOND = 1_000;
export const NO_ANSWER = "The server did not answer. Try sending it again.";

type Entry = {
  job: SendJob;
  attempts: number;
  /** True from the moment its frame was written until it is answered or its timer runs out. */
  inFlight: boolean;
  timer?: unknown;
};

export type SendQueue = ReturnType<typeof createSendQueue>;

export function createSendQueue(options: SendQueueOptions) {
  const {
    transmit,
    forget,
    onBusyChange,
    setTimer = (fn, ms) => setTimeout(fn, ms),
    clearTimer = (handle) => clearTimeout(handle as number),
    ackTimeoutMs = ACK_TIMEOUT_MS,
    maxAttempts = MAX_SEND_ATTEMPTS,
  } = options;
  const entries: Entry[] = [];
  const listeners = new Map<string, Set<SendListener>>();
  let busy = false;

  const notifyBusy = () => {
    const now = entries.length > 0;
    if (now === busy) return;
    busy = now;
    onBusyChange?.(now);
  };

  const heard = (conversationId: string): SendListener[] => [
    ...(listeners.get(conversationId) ?? []),
  ];

  const finish = (entry: Entry) => {
    clearTimer(entry.timer);
    entries.splice(entries.indexOf(entry), 1);
    forget(entry.job);
    notifyBusy();
  };

  const fail = (entry: Entry, reason: string) => {
    finish(entry);
    for (const l of heard(entry.job.conversationId))
      l.onFailed(entry.job, reason);
    pump();
  };

  const frameOf = ({
    clientMessageId,
    conversationId,
    text,
    uploadId,
  }: SendJob) =>
    JSON.stringify({
      type: "send",
      clientMessageId,
      conversationId,
      text,
      uploadId,
    });

  /** Writes the entry's frame and waits for the answer. Without an open connection it just waits for the next open. */
  function attempt(entry: Entry) {
    clearTimer(entry.timer);
    entry.timer = undefined;
    if (!transmit(frameOf(entry.job))) {
      entry.inFlight = false;
      return;
    }
    entry.attempts += 1;
    entry.inFlight = true;
    entry.timer = setTimer(() => onNoAnswer(entry), ackTimeoutMs);
  }

  function onNoAnswer(entry: Entry) {
    if (entry.attempts >= maxAttempts) {
      fail(entry, NO_ANSWER);
      return;
    }
    attempt(entry);
  }

  /** Starts the first waiting reply of every conversation that has none in flight. */
  function pump() {
    const busyConversations = new Set(
      entries
        .filter((e) => e.inFlight || e.timer)
        .map((e) => e.job.conversationId),
    );
    for (const entry of [...entries]) {
      if (busyConversations.has(entry.job.conversationId)) continue;
      busyConversations.add(entry.job.conversationId);
      attempt(entry);
    }
  }

  const retryDelay = (
    entry: Entry,
    retryAfterSeconds: number | null | undefined,
  ) =>
    retryAfterSeconds
      ? retryAfterSeconds * MS_PER_SECOND
      : Math.min(RETRY_CAP_MS, RETRY_BASE_MS * 2 ** (entry.attempts - 1));

  return {
    /** Adds a reply to its conversation's line. */
    enqueue(job: SendJob) {
      if (entries.some((e) => e.job.clientMessageId === job.clientMessageId))
        return;
      entries.push({ job, attempts: 0, inFlight: false });
      notifyBusy();
      pump();
    },

    /** Who hears about the replies of one conversation; returns the unsubscribe. */
    listen(conversationId: string, listener: SendListener): () => void {
      const set = listeners.get(conversationId) ?? new Set<SendListener>();
      set.add(listener);
      listeners.set(conversationId, set);
      return () => {
        set.delete(listener);
        if (set.size === 0) listeners.delete(conversationId);
      };
    },

    /** The server's answer to a send. Anything that is not a known reply's answer is ignored. */
    handle(event: RealtimeEvent) {
      if (event.type !== "send.ack" && event.type !== "send.error") return;
      const entry = entries.find(
        (e) => e.job.clientMessageId === event.clientMessageId,
      );
      if (!entry) return;
      if (event.type === "send.ack") {
        finish(entry);
        for (const l of heard(entry.job.conversationId))
          l.onAck(entry.job, event.message ?? null);
        pump();
        return;
      }
      if (!event.retryable || entry.attempts >= maxAttempts) {
        fail(entry, event.detail ?? NO_ANSWER);
        return;
      }
      clearTimer(entry.timer);
      entry.inFlight = false;
      entry.timer = setTimer(
        () => attempt(entry),
        retryDelay(entry, event.retryAfterSeconds),
      );
    },

    /** A connection opened: replies that were waiting for one go out now, and unanswered ones are asked again. */
    opened() {
      for (const entry of entries) {
        entry.inFlight = false;
        clearTimer(entry.timer);
        entry.timer = undefined;
      }
      pump();
    },

    /** How many replies are not answered yet. */
    get size() {
      return entries.length;
    },
  };
}

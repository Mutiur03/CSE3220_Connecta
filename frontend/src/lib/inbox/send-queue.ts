import type { Message } from "./inbox-api";
import type { RealtimeEvent } from "../realtime/realtime";

export type SendJob = {
  clientMessageId: string;
  conversationId: string;
  text: string;
  uploadId?: string;
};

export type SendListener = {
  onAck: (job: SendJob, message: Message | null) => void;
  onFailed: (job: SendJob, reason: string) => void;
};

export type SendQueueOptions = {
  transmit: (frame: string) => boolean;
  forget: (job: SendJob) => void;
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
    enqueue(job: SendJob) {
      if (entries.some((e) => e.job.clientMessageId === job.clientMessageId))
        return;
      entries.push({ job, attempts: 0, inFlight: false });
      notifyBusy();
      pump();
    },

    listen(conversationId: string, listener: SendListener): () => void {
      const set = listeners.get(conversationId) ?? new Set<SendListener>();
      set.add(listener);
      listeners.set(conversationId, set);
      return () => {
        set.delete(listener);
        if (set.size === 0) listeners.delete(conversationId);
      };
    },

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

    opened() {
      for (const entry of entries) {
        entry.inFlight = false;
        clearTimer(entry.timer);
        entry.timer = undefined;
      }
      pump();
    },

    get size() {
      return entries.length;
    },
  };
}

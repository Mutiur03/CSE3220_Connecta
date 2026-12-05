// Pure logic for the live inbox socket (backend protocol: README "Realtime"). No React here, so it
// is testable with a fake socket and fake timers.

import type { Message } from "./inbox-api";

export type RealtimeEvent = {
  type:
    | "message.created"
    | "participant.updated"
    | "conversation.assigned"
    | "message.status"
    | "inbox.refresh"
    | "send.ack"
    | "send.error"
    | "conversation.updated"
    | "command.result"
    | "command.error";
  /** Empty for inbox.refresh (many conversations changed: a history import). */
  conversationId: string;
  /** Empty for participant.updated (a customer name was stored), conversation.assigned and inbox.refresh. */
  messageId: string;
  channel: string;
  direction: string;
  newConversation: boolean;
  /** message.status only: the new status of one message, or of every message a receipt covers. */
  status?: string;
  /** message.status only: why a FAILED message was refused. */
  failureReason?: string | null;
  /** message.status only: a receipt (no messageId) covers every outbound message sent up to this ISO instant. */
  upTo?: string | null;
  /** message.created, and send.ack: the message itself, so an open thread can show it without a reload. */
  message?: Message | null;
  /** send.ack and send.error: the id the client gave the reply it sent. */
  clientMessageId?: string;
  /** send.error only: why the send was refused (INVALID, NOT_FOUND, RATE_LIMITED, ...). */
  code?: string;
  /** send.error only: whether sending the same reply again can work. */
  retryable?: boolean;
  /** send.error only, RATE_LIMITED: seconds until a send is allowed again. */
  retryAfterSeconds?: number | null;
  /** send.error and command.error: a short, safe explanation. */
  detail?: string;
  /** command.result and command.error: the request id the client gave the command. */
  id?: string;
  /** command.result only: what the command returned (null when nothing). */
  result?: unknown;
};

export type SocketLike = {
  onopen: (() => void) | null;
  onmessage: ((event: { data: unknown }) => void) | null;
  onclose: ((event: { code: number }) => void) | null;
  send(data: string): void;
  close(): void;
};

export const PING_INTERVAL_MS = 30_000;
export const REFRESH_DEBOUNCE_MS = 250;
/** A connection must stay open this long before the reconnect backoff starts over. */
export const STABLE_OPEN_MS = 10_000;
/** After this many consecutive 401s from the ticket route the client stops asking until the tab is shown again. */
export const MAX_CONSECUTIVE_UNAUTHORIZED = 3;
const BACKOFF_BASE_MS = 1_000;
const BACKOFF_CAP_MS = 30_000;
const REPLACED_BACKOFF_MS = 60_000;
/** Close code the server uses when a newer session of the same user replaced this one. */
const CLOSE_REPLACED = 4002;
const PING_FRAME = "ping";

/** http(s) API base to the ws(s) endpoint of the inbox socket. */
export function realtimeUrl(apiBase: string, ticket: string): string {
  const url = new URL("/ws/inbox", apiBase);
  url.protocol = url.protocol === "https:" ? "wss:" : "ws:";
  url.searchParams.set("ticket", ticket);
  return url.toString();
}

/** Exponential delay with jitter (50-100% of the step), capped. `random` is injectable for tests. */
export function backoffDelay(
  attempt: number,
  closeCode?: number,
  random: () => number = Math.random,
): number {
  const step =
    closeCode === CLOSE_REPLACED
      ? REPLACED_BACKOFF_MS
      : Math.min(BACKOFF_CAP_MS, BACKOFF_BASE_MS * 2 ** attempt);
  return Math.round(step * (0.5 + random() * 0.5));
}

/** The event, or null for pong frames, malformed JSON and anything that is not a message event. */
export function parseRealtimeEvent(raw: unknown): RealtimeEvent | null {
  if (typeof raw !== "string") return null;
  let value: unknown;
  try {
    value = JSON.parse(raw);
  } catch {
    return null;
  }
  if (typeof value !== "object" || value === null) return null;
  const e = value as Record<string, unknown>;
  if (e.type === "inbox.refresh") {
    return {
      type: e.type,
      conversationId: "",
      messageId: "",
      channel: "",
      direction: "",
      newConversation: false,
    };
  }
  if (
    (e.type === "command.result" || e.type === "command.error") &&
    typeof e.id === "string"
  ) {
    return {
      type: e.type,
      conversationId: "",
      messageId: "",
      channel: "",
      direction: "",
      newConversation: false,
      id: e.id,
      result: e.result ?? null,
      code: typeof e.code === "string" ? e.code : undefined,
      detail: typeof e.detail === "string" ? e.detail : undefined,
    };
  }
  if (
    (e.type === "send.ack" || e.type === "send.error") &&
    typeof e.clientMessageId === "string"
  ) {
    return {
      type: e.type,
      conversationId: "",
      messageId: "",
      channel: "",
      direction: "",
      newConversation: false,
      clientMessageId: e.clientMessageId,
      message: asMessage(e.message),
      code: typeof e.code === "string" ? e.code : undefined,
      retryable: e.retryable === true,
      retryAfterSeconds:
        typeof e.retryAfterSeconds === "number" ? e.retryAfterSeconds : null,
      detail: typeof e.detail === "string" ? e.detail : undefined,
    };
  }
  if (typeof e.conversationId !== "string") return null;
  if (
    e.type === "participant.updated" ||
    e.type === "conversation.assigned" ||
    e.type === "conversation.updated"
  ) {
    return {
      type: e.type,
      conversationId: e.conversationId,
      messageId: "",
      channel: "",
      direction: "",
      newConversation: false,
    };
  }
  if (e.type === "message.status" && typeof e.status === "string") {
    return {
      type: e.type,
      conversationId: e.conversationId,
      messageId: typeof e.messageId === "string" ? e.messageId : "",
      channel: "",
      direction: "",
      newConversation: false,
      status: e.status,
      failureReason:
        typeof e.failureReason === "string" ? e.failureReason : null,
      upTo: typeof e.upTo === "string" ? e.upTo : null,
    };
  }
  if (e.type !== "message.created" || typeof e.messageId !== "string") {
    return null;
  }
  return {
    type: e.type,
    conversationId: e.conversationId,
    messageId: e.messageId,
    channel: String(e.channel ?? ""),
    direction: String(e.direction ?? ""),
    newConversation: e.newConversation === true,
    message: asMessage(e.message),
  };
}

/** An answer to this tab's own send or command: not news about the inbox. */
export function isReply(event: { type: string }): boolean {
  return (
    event.type === "send.ack" ||
    event.type === "send.error" ||
    event.type === "command.result" ||
    event.type === "command.error"
  );
}

/** The pushed message when it has the fields the thread reads, else null (the thread then reloads instead). */
function asMessage(value: unknown): Message | null {
  if (typeof value !== "object" || value === null) return null;
  const m = value as Record<string, unknown>;
  return typeof m.id === "string" &&
    typeof m.sentAt === "string" &&
    (m.direction === "INBOUND" || m.direction === "OUTBOUND") &&
    Array.isArray(m.attachments)
    ? (m as unknown as Message)
    : null;
}

/** The list (no conversation) wants every event; a thread only its own conversation's. */
export function isRelevant(event: RealtimeEvent, conversationId?: string) {
  if (event.type === "inbox.refresh") return true;
  // A status move names the message and its new status: the open thread patches it in place, nothing reloads.
  if (event.type === "message.status") return false;
  // The answer to a send goes to the sender's own queue only.
  if (isReply(event)) return false;
  return !conversationId || event.conversationId === conversationId;
}

/** Runs `fn` once after `ms` of quiet, however many times `call` was hit. */
export function coalesce(fn: () => void, ms: number) {
  let timer: ReturnType<typeof setTimeout> | undefined;
  return {
    call() {
      clearTimeout(timer);
      timer = setTimeout(() => {
        timer = undefined;
        fn();
      }, ms);
    },
    cancel() {
      clearTimeout(timer);
      timer = undefined;
    },
  };
}

/** Thrown by `fetchTicket` when the ticket route answered 401 (an expired session). */
export class TicketUnauthorizedError extends Error {}

/** A single-use socket ticket for the signed-in member; the Next route proxies the backend call. */
export async function fetchRealtimeTicket(orgId: string): Promise<string> {
  const res = await fetch(`/api/organizations/${orgId}/realtime/tickets`, {
    method: "POST",
  });
  if (res.status === 401) throw new TicketUnauthorizedError();
  if (!res.ok) throw new Error(`ticket ${res.status}`);
  return (await res.json()).ticket as string;
}

/** Calls `onShown` each time the tab becomes visible; returns the unsubscribe. */
function onTabShown(onShown: () => void): () => void {
  if (typeof document === "undefined") return () => {};
  const listener = () => {
    if (document.visibilityState === "visible") onShown();
  };
  document.addEventListener("visibilitychange", listener);
  return () => document.removeEventListener("visibilitychange", listener);
}

export type RealtimeClientOptions = {
  /** A fresh single-use ticket. Rejects when none can be had; throws `TicketUnauthorizedError` on 401. */
  fetchTicket: () => Promise<string>;
  createSocket: (url: string) => SocketLike;
  apiBase: string;
  onEvent: (event: RealtimeEvent) => void;
  /** After any connection that follows an earlier one: events in between were not replayed. */
  onReconnect: () => void;
  /** Every time a connection opens, the first one too: the moment a waiting send can go out. */
  onOpen?: () => void;
  /** Called for each 401 up to the cap, so the page can renew the session. */
  onUnauthorized?: () => void;
  /** Wakes a client that gave up after repeated 401s. Defaults to the tab becoming visible. */
  subscribeShown?: (onShown: () => void) => () => void;
  random?: () => number;
};

/** The function that stops a client; `send` writes a text frame, and is false when no connection is open. */
export type RealtimeClientHandle = (() => void) & {
  send: (frame: string) => boolean;
};

/** Keeps one socket alive: ticket, connect, ping, reconnect with backoff. Returns a stop function with `send`. */
export function startRealtimeClient(
  options: RealtimeClientOptions,
): RealtimeClientHandle {
  const {
    fetchTicket,
    createSocket,
    apiBase,
    onEvent,
    onReconnect,
    onOpen,
    onUnauthorized,
    subscribeShown = onTabShown,
    random,
  } = options;
  let stopped = false;
  let attempt = 0;
  let everConnected = false;
  let socket: SocketLike | undefined;
  let ready = false;
  let pingTimer: ReturnType<typeof setInterval> | undefined;
  let retryTimer: ReturnType<typeof setTimeout> | undefined;
  let stableTimer: ReturnType<typeof setTimeout> | undefined;
  let unauthorized = 0;
  let unsubscribeShown: (() => void) | undefined;

  const retry = (closeCode?: number) => {
    if (stopped) return;
    retryTimer = setTimeout(
      connect,
      backoffDelay(attempt++, closeCode, random),
    );
  };

  /** A dead session: stop retrying and refreshing until the tab is shown again. */
  const giveUp = () => {
    unsubscribeShown ??= subscribeShown(() => {
      unsubscribeShown?.();
      unsubscribeShown = undefined;
      unauthorized = 0;
      attempt = 0;
      void connect();
    });
  };

  async function connect() {
    let ticket: string;
    try {
      ticket = await fetchTicket();
    } catch (error) {
      if (stopped) return;
      if (error instanceof TicketUnauthorizedError) {
        if (++unauthorized > MAX_CONSECUTIVE_UNAUTHORIZED) {
          giveUp();
          return;
        }
        onUnauthorized?.();
      } else {
        unauthorized = 0;
      }
      retry();
      return;
    }
    if (stopped) return;
    unauthorized = 0;
    const opened = createSocket(realtimeUrl(apiBase, ticket));
    socket = opened;
    opened.onopen = () => {
      stableTimer = setTimeout(() => (attempt = 0), STABLE_OPEN_MS);
      if (everConnected) onReconnect();
      everConnected = true;
      ready = true;
      pingTimer = setInterval(() => opened.send(PING_FRAME), PING_INTERVAL_MS);
      onOpen?.();
    };
    opened.onmessage = ({ data }) => {
      const event = parseRealtimeEvent(data);
      if (event) onEvent(event);
    };
    opened.onclose = ({ code }) => {
      ready = false;
      clearInterval(pingTimer);
      clearTimeout(stableTimer);
      retry(code);
    };
  }

  void connect();
  const stop = () => {
    stopped = true;
    ready = false;
    clearInterval(pingTimer);
    clearTimeout(retryTimer);
    clearTimeout(stableTimer);
    unsubscribeShown?.();
    if (socket) {
      socket.onclose = null;
      socket.close();
    }
  };
  return Object.assign(stop, {
    send: (frame: string) => {
      if (!ready || !socket) return false;
      try {
        socket.send(frame);
        return true;
      } catch {
        return false;
      }
    },
  });
}

import type { Message } from "../inbox/inbox-api";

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
  conversationId: string;
  messageId: string;
  channel: string;
  direction: string;
  newConversation: boolean;
  status?: string;
  failureReason?: string | null;
  upTo?: string | null;
  message?: Message | null;
  clientMessageId?: string;
  code?: string;
  retryable?: boolean;
  retryAfterSeconds?: number | null;
  detail?: string;
  id?: string;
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
export const STABLE_OPEN_MS = 10_000;
export const MAX_CONSECUTIVE_UNAUTHORIZED = 3;
const BACKOFF_BASE_MS = 1_000;
const BACKOFF_CAP_MS = 30_000;
const REPLACED_BACKOFF_MS = 60_000;
const CLOSE_REPLACED = 4002;
const PING_FRAME = "ping";

export function realtimeUrl(apiBase: string, ticket: string): string {
  const url = new URL("/ws/inbox", apiBase);
  url.protocol = url.protocol === "https:" ? "wss:" : "ws:";
  url.searchParams.set("ticket", ticket);
  return url.toString();
}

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

export function isReply(event: { type: string }): boolean {
  return (
    event.type === "send.ack" ||
    event.type === "send.error" ||
    event.type === "command.result" ||
    event.type === "command.error"
  );
}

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

export function isRelevant(event: RealtimeEvent, conversationId?: string) {
  if (event.type === "inbox.refresh") return true;
  if (event.type === "message.status") return false;
  if (isReply(event)) return false;
  return !conversationId || event.conversationId === conversationId;
}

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

export class TicketUnauthorizedError extends Error {}

export async function fetchRealtimeTicket(orgId: string): Promise<string> {
  const res = await fetch(`/api/organizations/${orgId}/realtime/tickets`, {
    method: "POST",
  });
  if (res.status === 401) throw new TicketUnauthorizedError();
  if (!res.ok) throw new Error(`ticket ${res.status}`);
  return (await res.json()).ticket as string;
}

function onTabShown(onShown: () => void): () => void {
  if (typeof document === "undefined") return () => {};
  const listener = () => {
    if (document.visibilityState === "visible") onShown();
  };
  document.addEventListener("visibilitychange", listener);
  return () => document.removeEventListener("visibilitychange", listener);
}

export type RealtimeClientOptions = {
  fetchTicket: () => Promise<string>;
  createSocket: (url: string) => SocketLike;
  apiBase: string;
  onEvent: (event: RealtimeEvent) => void;
  onReconnect: () => void;
  onOpen?: () => void;
  onUnauthorized?: () => void;
  subscribeShown?: (onShown: () => void) => () => void;
  random?: () => number;
};

export type RealtimeClientHandle = (() => void) & {
  send: (frame: string) => boolean;
};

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

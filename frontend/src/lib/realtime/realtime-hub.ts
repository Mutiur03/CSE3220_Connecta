import { apiBaseUrl } from "@/lib/shared/api";
import {
  fetchRealtimeTicket,
  startRealtimeClient,
  type RealtimeEvent,
  type SocketLike,
} from "@/lib/realtime/realtime";

export type RealtimeSubscriber = {
  onEvent?: (event: RealtimeEvent) => void;
  onReconnect?: () => void;
  onOpen?: () => void;
  onUnauthorized?: () => void;
};

type Connection = {
  subscribers: Set<RealtimeSubscriber>;
  stop: () => void;
  send: (frame: string) => boolean;
  closeTimer?: ReturnType<typeof setTimeout>;
};

const connections = new Map<string, Connection>();

const CLOSE_DELAY_MS = 0;

function fanOut(
  connection: Connection,
  call: (subscriber: RealtimeSubscriber) => void,
) {
  for (const subscriber of connection.subscribers) {
    try {
      call(subscriber);
    } catch (error) {
      console.error("realtime subscriber failed", error);
    }
  }
}

function open(orgId: string): Connection {
  const connection: Connection = {
    subscribers: new Set(),
    stop: () => {},
    send: () => false,
  };
  const client = startRealtimeClient({
    apiBase: apiBaseUrl(),
    createSocket: (url) => new WebSocket(url) as SocketLike,
    fetchTicket: () => fetchRealtimeTicket(orgId),
    onEvent: (event) => fanOut(connection, (s) => s.onEvent?.(event)),
    onReconnect: () => fanOut(connection, (s) => s.onReconnect?.()),
    onOpen: () => fanOut(connection, (s) => s.onOpen?.()),
    onUnauthorized: () => fanOut(connection, (s) => s.onUnauthorized?.()),
  });
  connection.stop = client;
  connection.send = client.send;
  return connection;
}

export function sendRealtimeFrame(orgId: string, frame: string): boolean {
  return connections.get(orgId)?.send(frame) ?? false;
}

export function subscribeRealtime(
  orgId: string,
  subscriber: RealtimeSubscriber,
): () => void {
  let connection = connections.get(orgId);
  if (!connection) {
    connection = open(orgId);
    connections.set(orgId, connection);
  }
  clearTimeout(connection.closeTimer);
  connection.closeTimer = undefined;
  const joined = connection;
  joined.subscribers.add(subscriber);

  return () => {
    joined.subscribers.delete(subscriber);
    if (joined.subscribers.size > 0) return;
    joined.closeTimer = setTimeout(() => {
      if (joined.subscribers.size > 0) return;
      joined.stop();
      if (connections.get(orgId) === joined) connections.delete(orgId);
    }, CLOSE_DELAY_MS);
  };
}

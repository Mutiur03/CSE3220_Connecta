import type { FailureReason, Message, MessageStatus } from "./inbox-api";
import type { RealtimeEvent } from "../realtime/realtime";

const RANK: Record<MessageStatus, number> = {
  QUEUED: 0,
  SENDING: 1,
  SENT: 2,
  DELIVERED: 3,
  READ: 4,
  FAILED: 5,
  UNCERTAIN: 5,
};

const RECEIPT_MOVES: Partial<Record<MessageStatus, readonly MessageStatus[]>> =
  {
    DELIVERED: ["SENT"],
    READ: ["SENT", "DELIVERED"],
  };

const rankOf = (status: MessageStatus | undefined) => RANK[status ?? "SENT"];

function moveOne(messages: Message[], event: RealtimeEvent): Message[] {
  const status = event.status as MessageStatus;
  if (!(status in RANK)) return messages;
  if (event.messageId) {
    return messages.map((m) =>
      m.id === event.messageId && rankOf(m.status) <= RANK[status]
        ? {
            ...m,
            status,
            failureReason: (event.failureReason ??
              null) as FailureReason | null,
          }
        : m,
    );
  }
  const from = RECEIPT_MOVES[status];
  const until = event.upTo ? Date.parse(event.upTo) : NaN;
  if (!from || Number.isNaN(until)) return messages;
  return messages.map((m) =>
    m.direction === "OUTBOUND" &&
    m.status &&
    from.includes(m.status) &&
    Date.parse(m.sentAt) <= until
      ? { ...m, status }
      : m,
  );
}

function addOne(messages: Message[], event: RealtimeEvent): Message[] {
  const added = event.message;
  if (!added) return messages;
  return messages.some((m) => m.id === added.id)
    ? messages
    : [added, ...messages];
}

function applyOne(messages: Message[], event: RealtimeEvent): Message[] {
  if (event.type === "message.created") return addOne(messages, event);
  if (event.type === "message.status") return moveOne(messages, event);
  return messages;
}

export const applyThreadEvents = (
  messages: Message[],
  events: readonly RealtimeEvent[],
): Message[] => events.reduce(applyOne, messages);

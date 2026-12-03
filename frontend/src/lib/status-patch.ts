import type { FailureReason, Message, MessageStatus } from "./inbox-api";
import type { RealtimeEvent } from "./realtime";

/**
 * How far a send has gone. FAILED and UNCERTAIN end a send, like DELIVERED and READ end a good one. An event never
 * moves a message to a lower rank, so applying the same events over a list fetched earlier or later gives a right answer.
 */
const RANK: Record<MessageStatus, number> = {
  QUEUED: 0,
  SENDING: 1,
  SENT: 2,
  DELIVERED: 3,
  READ: 4,
  FAILED: 5,
  UNCERTAIN: 5,
};

/** A receipt moves only messages that have not passed its point yet, the same rule the backend applies. */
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

/** A reply we sent that the fetched list does not hold yet goes in as the newest message. */
function addOne(messages: Message[], event: RealtimeEvent): Message[] {
  const added = event.message;
  if (!added || added.direction !== "OUTBOUND") return messages;
  return messages.some((m) => m.id === added.id)
    ? messages
    : [added, ...messages];
}

function applyOne(messages: Message[], event: RealtimeEvent): Message[] {
  if (event.type === "message.created") return addOne(messages, event);
  if (event.type === "message.status") return moveOne(messages, event);
  return messages;
}

/** The thread (newest first) with what arrived over the socket since: new replies and status moves, in order. */
export const applyThreadEvents = (
  messages: Message[],
  events: readonly RealtimeEvent[],
): Message[] => events.reduce(applyOne, messages);

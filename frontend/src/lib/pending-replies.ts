import type { Message } from "./inbox-api";

/** A reply the agent sent that the server's list does not show yet. */
export type PendingReply = {
  id: string;
  text: string;
  at: number;
  /** When its send finished; absent while it still waits for its turn or is in flight. */
  settledAt?: number;
};

/** The server stamps its own clock; this much difference from the browser still counts as the same send. */
const CLOCK_SKEW_MS = 5000;

/** A reply whose send finished but never shows up in the list is dropped after this long. */
export const PENDING_EXPIRES_MS = 60_000;

/**
 * The pending replies the server's list does not hold yet. A reply is held once an outbound message with the
 * same text and a send time not before it is in the list; each listed message covers one reply.
 */
export function unmatchedReplies(
  pending: readonly PendingReply[],
  messages: readonly Message[],
): PendingReply[] {
  const used = new Set<string>();
  return pending.filter((reply) => {
    const hit = messages.find(
      (m) =>
        m.direction === "OUTBOUND" &&
        !used.has(m.id) &&
        m.text === reply.text &&
        Date.parse(m.sentAt) >= reply.at - CLOCK_SKEW_MS,
    );
    if (hit) used.add(hit.id);
    return !hit;
  });
}

/** Whether the reply's own send has not finished yet. */
export const isWaiting = (reply: PendingReply): boolean =>
  reply.settledAt === undefined;

/** Drops the replies whose send finished more than `PENDING_EXPIRES_MS` ago; a waiting one never expires. */
export function withoutExpired(
  pending: readonly PendingReply[],
  now: number,
): PendingReply[] {
  return pending.filter(
    (r) => r.settledAt === undefined || now - r.settledAt < PENDING_EXPIRES_MS,
  );
}

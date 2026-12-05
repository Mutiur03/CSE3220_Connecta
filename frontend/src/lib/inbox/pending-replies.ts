import type { Message } from "./inbox-api";

export type PendingReply = {
  id: string;
  text: string;
  at: number;
  settledAt?: number;
  messageId?: string;
};

const CLOCK_SKEW_MS = 5000;

export const PENDING_EXPIRES_MS = 60_000;

export function unmatchedReplies(
  pending: readonly PendingReply[],
  messages: readonly Message[],
): PendingReply[] {
  const used = new Set<string>();
  for (const reply of pending) {
    if (reply.messageId && messages.some((m) => m.id === reply.messageId))
      used.add(reply.messageId);
  }
  return pending.filter((reply) => {
    if (reply.messageId) return !used.has(reply.messageId);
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

export const isWaiting = (reply: PendingReply): boolean =>
  reply.settledAt === undefined;

export function withoutExpired(
  pending: readonly PendingReply[],
  now: number,
): PendingReply[] {
  return pending.filter(
    (r) => r.settledAt === undefined || now - r.settledAt < PENDING_EXPIRES_MS,
  );
}

/** Fires on window when this tab marks a conversation read, so the title count drops at once. */
export const READ_STATE_EVENT = "connecta:read-state-changed";

const MAX_SHOWN = 99;

/**
 * Whether a live event can change the unread count. A status move, the answer to a send and our own reply cannot
 * (opening a thread marks it read on its own), so sending replies costs no count request.
 */
export function affectsUnreadCount(event: {
  type: string;
  direction: string;
}): boolean {
  if (event.type === "message.status") return false;
  if (event.type === "send.ack" || event.type === "send.error") return false;
  return !(event.type === "message.created" && event.direction === "OUTBOUND");
}
const COUNT_PREFIX = /^\(\d+\+?\) /;

/** The title with its "(3) " prefix replaced by one for `count`; no prefix at 0. 100 or more reads "(99+) ". */
export function withUnreadCount(title: string, count: number): string {
  const bare = title.replace(COUNT_PREFIX, "");
  if (count <= 0) return bare;
  return `(${count > MAX_SHOWN ? `${MAX_SHOWN}+` : count}) ${bare}`;
}

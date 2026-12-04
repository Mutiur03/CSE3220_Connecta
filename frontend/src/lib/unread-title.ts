/** Fires on window when this tab marks a conversation read, so the title count drops at once. */
export const READ_STATE_EVENT = "connecta:read-state-changed";

const MAX_SHOWN = 99;
const COUNT_PREFIX = /^\(\d+\+?\) /;

/** The title with its "(3) " prefix replaced by one for `count`; no prefix at 0. 100 or more reads "(99+) ". */
export function withUnreadCount(title: string, count: number): string {
  const bare = title.replace(COUNT_PREFIX, "");
  if (count <= 0) return bare;
  return `(${count > MAX_SHOWN ? `${MAX_SHOWN}+` : count}) ${bare}`;
}

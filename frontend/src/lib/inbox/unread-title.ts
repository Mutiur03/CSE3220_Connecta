import { isReply } from "../realtime/realtime";

const MAX_SHOWN = 99;

export function affectsUnreadCount(event: {
  type: string;
  direction: string;
}): boolean {
  if (event.type === "message.status") return false;
  if (isReply(event)) return false;
  return !(event.type === "message.created" && event.direction === "OUTBOUND");
}
const COUNT_PREFIX = /^\(\d+\+?\) /;

export function withUnreadCount(title: string, count: number): string {
  const bare = title.replace(COUNT_PREFIX, "");
  if (count <= 0) return bare;
  return `(${count > MAX_SHOWN ? `${MAX_SHOWN}+` : count}) ${bare}`;
}

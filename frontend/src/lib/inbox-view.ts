import type { ChannelHealth } from "./inbox-api";

export const INBOX_QUERY_MAX_LENGTH = 100;

export const INBOX_CHANNELS = ["INSTAGRAM", "MESSENGER"] as const;
export type InboxChannel = (typeof INBOX_CHANNELS)[number];

export const INBOX_CHANNEL_LABELS: Record<InboxChannel, string> = {
  INSTAGRAM: "Instagram",
  MESSENGER: "Messenger",
};

export const UNKNOWN_PARTICIPANT = "Unknown contact";

export const INBOX_TABS = ["OPEN", "CLOSED", "ALL"] as const;
export type InboxTab = (typeof INBOX_TABS)[number];

export const INBOX_TAB_LABELS: Record<InboxTab, string> = {
  OPEN: "Open",
  CLOSED: "Closed",
  ALL: "All",
};

export const INBOX_ASSIGNEES = ["me", "none"] as const;
export type InboxAssignee = (typeof INBOX_ASSIGNEES)[number];

export const INBOX_ASSIGNEE_LABELS = {
  everyone: "Anyone",
  me: "Mine",
  none: "Unassigned",
} as const;

export type InboxFilters = {
  q?: string;
  channel?: InboxChannel;
  tab?: InboxTab;
  assignee?: InboxAssignee;
};

export const apiStatus = (tab: InboxTab | undefined) =>
  tab === "ALL" ? undefined : (tab ?? "OPEN");

type SearchParams = Record<string, string | string[] | undefined>;

const firstValue = (raw: string | string[] | undefined) =>
  (Array.isArray(raw) ? raw[0] : raw) ?? "";

export function parseInboxFilters(params: SearchParams): InboxFilters {
  const q = firstValue(params.q).trim().slice(0, INBOX_QUERY_MAX_LENGTH);
  const channel = firstValue(params.channel);
  const status = firstValue(params.status).toUpperCase();
  const assignee = firstValue(params.assignee).toLowerCase();
  return {
    q: q || undefined,
    channel: INBOX_CHANNELS.find((known) => known === channel),
    tab: INBOX_TABS.find((known) => known !== "OPEN" && known === status),
    assignee: INBOX_ASSIGNEES.find((known) => known === assignee),
  };
}

export const hasInboxFilters = (filters: InboxFilters) =>
  Boolean(filters.q || filters.channel || filters.assignee);

export const unassignedLabel = (count: number | null) =>
  count === null
    ? INBOX_ASSIGNEE_LABELS.none
    : `${INBOX_ASSIGNEE_LABELS.none} (${count})`;

type Held = {
  status: "OPEN" | "CLOSED";
  assignee: { online: boolean } | null;
};

export const heldByOffline = (conversation: Held) =>
  conversation.status === "OPEN" && conversation.assignee?.online === false;

export function inboxListQuery(
  filters: InboxFilters,
  page = 0,
  size?: number,
): string {
  const query = new URLSearchParams();
  if (filters.q) query.set("q", filters.q);
  if (filters.channel) query.set("channel", filters.channel);
  if (filters.assignee) query.set("assignee", filters.assignee);
  if (filters.tab) query.set("status", filters.tab);
  if (page > 0) query.set("page", String(page));
  if (size !== undefined) query.set("size", String(size));
  return query.toString();
}

export function inboxHref(
  listPath: string,
  filters: InboxFilters,
  page = 0,
): string {
  const search = inboxListQuery(filters, page);
  return search ? `${listPath}?${search}` : listPath;
}

export const participantLabel = (name: string | null) =>
  name?.trim() || UNKNOWN_PARTICIPANT;

export const MESSAGES_PAGE_SIZE = 30;

export const readingOrder = <T>(newestFirst: readonly T[]): T[] =>
  [...newestFirst].reverse();

export const avatarInitials = (name: string | null) => {
  const letters = (name ?? "")
    .trim()
    .split(/\s+/)
    .slice(0, 2)
    .map((part) => part.charAt(0).toUpperCase())
    .join("");
  return letters || "?";
};

const AVATAR_TONES = ["bg-hover", "bg-selected"] as const;

export const avatarTone = (name: string | null) => {
  let hash = 0;
  for (const char of name?.trim() ?? "") {
    hash = (hash * 31 + char.charCodeAt(0)) % AVATAR_TONES.length;
  }
  return AVATAR_TONES[hash];
};

export const participantsLabel = (
  participants: readonly { displayName: string | null }[],
) => {
  const names = participants
    .map((participant) => participant.displayName?.trim())
    .filter((name): name is string => Boolean(name));
  return names.length > 0 ? names.join(", ") : UNKNOWN_PARTICIPANT;
};

export function threadHref(
  threadPath: string,
  filters: InboxFilters = {},
  listPage = 0,
  history = 0,
): string {
  const query = new URLSearchParams(inboxListQuery(filters, listPage));
  if (history > 0) query.set("history", String(history));
  const search = query.toString();
  return search ? `${threadPath}?${search}` : threadPath;
}

export const nextStatus = (status: "OPEN" | "CLOSED") =>
  status === "OPEN" ? "CLOSED" : "OPEN";

export const GROUP_GAP_MS = 5 * 60_000;

type Groupable = {
  id: string;
  direction: "INBOUND" | "OUTBOUND";
  sentAt: string;
  senderId: string | null;
  senderName: string | null;
  status?: string;
};

export type MessageGroup<T> = {
  key: string;
  outbound: boolean;
  senderName: string | null;
  messages: T[];
};

export type ThreadDay<T> = {
  key: string;
  label: string;
  groups: MessageGroup<T>[];
};

const dayKey = (date: Date) =>
  `${date.getFullYear()}-${date.getMonth()}-${date.getDate()}`;

export function dayLabel(iso: string, now: Date): string {
  const day = dayKey(new Date(iso));
  if (day === dayKey(now)) return "Today";
  const yesterday = new Date(now);
  yesterday.setDate(now.getDate() - 1);
  if (day === dayKey(yesterday)) return "Yesterday";
  return new Date(iso).toLocaleDateString("en", {
    weekday: "long",
    month: "long",
    day: "numeric",
    year: "numeric",
  });
}

const needsAttention = ({ status }: Groupable) =>
  status === "FAILED" || status === "UNCERTAIN";

const sameGroup = (previous: Groupable, next: Groupable) =>
  !needsAttention(previous) &&
  !needsAttention(next) &&
  previous.direction === next.direction &&
  previous.senderId === next.senderId &&
  new Date(next.sentAt).getTime() - new Date(previous.sentAt).getTime() <=
    GROUP_GAP_MS;

export function groupThread<T extends Groupable>(
  oldestFirst: readonly T[],
  now: Date,
): ThreadDay<T>[] {
  const days: ThreadDay<T>[] = [];
  for (const message of oldestFirst) {
    const key = dayKey(new Date(message.sentAt));
    let day = days.at(-1);
    if (day?.key !== key) {
      day = { key, label: dayLabel(message.sentAt, now), groups: [] };
      days.push(day);
    }
    const group = day.groups.at(-1);
    const last = group?.messages.at(-1);
    if (group && last && sameGroup(last, message)) {
      group.messages.push(message);
    } else {
      day.groups.push({
        key: message.id,
        outbound: message.direction === "OUTBOUND",
        senderName: message.senderName,
        messages: [message],
      });
    }
  }
  return days;
}

const CHANNEL_HEALTH_TEXT: Record<Exclude<ChannelHealth, "OK">, string> = {
  RECONNECT_NEEDED:
    "This channel needs to be reconnected. Replies may fail until an admin reconnects it.",
  SUBSCRIPTION_FAILED: "Live message delivery may be delayed on this channel.",
};

export const channelHealthText = (health: ChannelHealth): string | null =>
  health === "OK" ? null : (CHANNEL_HEALTH_TEXT[health] ?? null);

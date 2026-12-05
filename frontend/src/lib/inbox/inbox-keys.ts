export const INBOX_SHORTCUTS = [
  { key: "J", action: "next", label: "Next conversation" },
  { key: "K", action: "previous", label: "Previous conversation" },
  { key: "E", action: "toggleStatus", label: "Close or reopen" },
  { key: "R", action: "reply", label: "Write a reply" },
  { key: "/", action: "search", label: "Search conversations" },
  { key: "?", action: "help", label: "Show these shortcuts" },
] as const;

export type InboxShortcutAction = (typeof INBOX_SHORTCUTS)[number]["action"];

type KeyLike = {
  key: string;
  ctrlKey: boolean;
  metaKey: boolean;
  altKey: boolean;
};

export function shortcutFor(event: KeyLike): InboxShortcutAction | null {
  if (event.ctrlKey || event.metaKey || event.altKey) return null;
  const key = event.key.length === 1 ? event.key.toUpperCase() : event.key;
  return (
    INBOX_SHORTCUTS.find((shortcut) => shortcut.key === key)?.action ?? null
  );
}

const TYPING_TAGS = new Set(["INPUT", "TEXTAREA", "SELECT"]);

export const isTypingTarget = (target: EventTarget | null) =>
  target instanceof HTMLElement &&
  (TYPING_TAGS.has(target.tagName) || target.isContentEditable === true);

export function neighbourIndex(
  count: number,
  current: number,
  step: 1 | -1,
): number | null {
  if (count === 0) return null;
  if (current < 0) return step === 1 ? 0 : count - 1;
  const next = current + step;
  return next >= 0 && next < count ? next : null;
}

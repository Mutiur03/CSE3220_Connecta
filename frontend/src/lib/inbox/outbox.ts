export type OutboxEntry = { id: string; text: string; at: number };

export const outboxKey = (orgId: string, conversationId: string): string =>
  `connecta:outbox:${orgId}:${conversationId}`;

const isEntry = (value: unknown): value is OutboxEntry => {
  const entry = value as Partial<OutboxEntry> | null;
  return (
    typeof entry?.id === "string" &&
    typeof entry.text === "string" &&
    typeof entry.at === "number"
  );
};

export function loadOutbox(key: string): OutboxEntry[] {
  try {
    const parsed: unknown = JSON.parse(
      window.localStorage.getItem(key) ?? "[]",
    );
    return Array.isArray(parsed) ? parsed.filter(isEntry) : [];
  } catch {
    return [];
  }
}

function save(key: string, entries: OutboxEntry[]): void {
  try {
    if (entries.length)
      window.localStorage.setItem(key, JSON.stringify(entries));
    else window.localStorage.removeItem(key);
  } catch {}
}

export const addToOutbox = (key: string, entry: OutboxEntry): void =>
  save(key, [...loadOutbox(key), entry]);

export const removeFromOutbox = (key: string, ids: readonly string[]): void =>
  save(
    key,
    loadOutbox(key).filter((e) => !ids.includes(e.id)),
  );

export function formatDate(iso: string, timeZone?: string): string {
  return new Date(iso).toLocaleDateString("en", {
    dateStyle: "medium",
    timeZone,
  });
}

export function invitationStatusLabel(
  status: "PENDING" | "ACCEPTED" | "REVOKED",
  expiresAt: string,
  now: Date,
): string {
  if (status === "ACCEPTED") return "Accepted";
  if (status === "REVOKED") return "Revoked";
  return new Date(expiresAt) > now ? "Pending" : "Expired";
}

export function formatPrice(value: number): string {
  return value.toFixed(2);
}

export function formatDateTime(iso: string, timeZone?: string): string {
  return new Date(iso).toLocaleString("en", {
    dateStyle: "medium",
    timeStyle: "short",
    timeZone,
  });
}

export function formatTime(iso: string, timeZone?: string): string {
  return new Date(iso).toLocaleTimeString("en", {
    timeStyle: "short",
    timeZone,
  });
}

const MINUTE_MS = 60_000;
const HOUR_MS = 60 * MINUTE_MS;
const DAY_MS = 24 * HOUR_MS;
const RELATIVE_LIMIT_DAYS = 7;
const relative = new Intl.RelativeTimeFormat("en", { numeric: "auto" });

export function formatRelative(iso: string, now: Date): string {
  const elapsed = Math.max(0, now.getTime() - new Date(iso).getTime());
  if (elapsed < MINUTE_MS) return "just now";
  if (elapsed < HOUR_MS) {
    return relative.format(-Math.floor(elapsed / MINUTE_MS), "minute");
  }
  if (elapsed < DAY_MS) {
    return relative.format(-Math.floor(elapsed / HOUR_MS), "hour");
  }
  if (elapsed < RELATIVE_LIMIT_DAYS * DAY_MS) {
    return relative.format(-Math.floor(elapsed / DAY_MS), "day");
  }
  return formatDate(iso);
}

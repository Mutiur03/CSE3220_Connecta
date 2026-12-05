import {
  formatDuration,
  parseRange,
  type DateRange,
} from "./availability-report-view";

export const ANALYTICS_DEFAULT_DAYS = 30;
export const ANALYTICS_MAX_DAYS = 366;
export const DEFAULT_ZONE = "UTC";

const SECONDS_PER_MINUTE = 60;

const first = (raw: string | string[] | undefined) =>
  Array.isArray(raw) ? raw[0] : raw;

export function parseZone(
  raw: string | string[] | undefined,
): string | undefined {
  const zone = first(raw);
  if (!zone) return undefined;
  try {
    new Intl.DateTimeFormat("en", { timeZone: zone });
    return zone;
  } catch {
    return undefined;
  }
}

export function todayIn(zone: string, now: Date): Date {
  const iso = new Intl.DateTimeFormat("en-CA", { timeZone: zone }).format(now);
  return new Date(`${iso}T00:00:00Z`);
}

export const parseAnalyticsRange = (
  rawFrom: string | string[] | undefined,
  rawTo: string | string[] | undefined,
  today: Date,
): DateRange =>
  parseRange(rawFrom, rawTo, today, {
    defaultDays: ANALYTICS_DEFAULT_DAYS,
    maxDays: ANALYTICS_MAX_DAYS,
  });

export function formatSeconds(seconds: number | null): string {
  if (seconds === null) return "–";
  if (seconds > 0 && seconds < SECONDS_PER_MINUTE) return `${seconds}s`;
  return formatDuration(seconds);
}

export function barPercent(count: number, max: number): number {
  if (count <= 0 || max <= 0) return 0;
  return Math.max(2, Math.round((count / max) * 100));
}

export const shortDate = (iso: string): string =>
  new Date(`${iso}T00:00:00Z`).toLocaleDateString("en", {
    month: "short",
    day: "numeric",
    timeZone: "UTC",
  });

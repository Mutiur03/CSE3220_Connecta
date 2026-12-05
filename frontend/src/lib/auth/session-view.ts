const BROWSERS: [RegExp, string][] = [
  [/Edg(?:e|A|iOS)?\//, "Edge"],
  [/OPR\/|Opera/, "Opera"],
  [/Firefox\/|FxiOS\//, "Firefox"],
  [/Chrome\/|CriOS\//, "Chrome"],
  [/Safari\//, "Safari"],
];

const SYSTEMS: [RegExp, string][] = [
  [/iPhone|iPad|iPod/, "iOS"],
  [/Android/, "Android"],
  [/Windows/, "Windows"],
  [/Mac OS X|Macintosh/, "macOS"],
  [/CrOS/, "ChromeOS"],
  [/Linux/, "Linux"],
];

const UNKNOWN_DEVICE = "Unknown device";

const firstMatch = (table: [RegExp, string][], agent: string) =>
  table.find(([pattern]) => pattern.test(agent))?.[1];

export function deviceLabel(userAgent: string | null): string {
  if (!userAgent) return UNKNOWN_DEVICE;
  const browser = firstMatch(BROWSERS, userAgent);
  const system = firstMatch(SYSTEMS, userAgent);
  if (browser && system) return `${browser} on ${system}`;
  return browser ?? system ?? UNKNOWN_DEVICE;
}

export type DeviceKind = "phone" | "tablet" | "desktop" | "unknown";

export function deviceKind(userAgent: string | null): DeviceKind {
  if (!userAgent) return "unknown";
  if (/iPad|Tablet/.test(userAgent)) return "tablet";
  if (/iPhone|iPod|Android.*Mobile/.test(userAgent)) return "phone";
  if (/Android/.test(userAgent)) return "tablet";
  return /Windows|Macintosh|Mac OS X|CrOS|Linux/.test(userAgent)
    ? "desktop"
    : "unknown";
}

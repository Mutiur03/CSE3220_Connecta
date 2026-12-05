import { PAGE_SIZE } from "../org/org-api";

export const ORG_PAGE_SIZE = PAGE_SIZE;

export const MAX_PAGE_INDEX = 10_000;

export function parsePageParam(raw: string | string[] | undefined): number {
  const value = Array.isArray(raw) ? raw[0] : raw;
  const page = Number(value);
  if (!Number.isSafeInteger(page) || page < 0) return 0;
  return Math.min(page, MAX_PAGE_INDEX);
}

export function pageCount(totalElements: number, size: number): number {
  return Math.max(1, Math.ceil(totalElements / size));
}

export function pageRange(
  page: number,
  size: number,
  totalElements: number,
): { from: number; to: number } | null {
  if (totalElements === 0) return null;
  const from = page * size + 1;
  if (from > totalElements) return null;
  return { from, to: Math.min(totalElements, (page + 1) * size) };
}

export function pageHref(
  pathname: string,
  current: Record<string, number>,
  key: string,
  page: number,
): string {
  const query = new URLSearchParams();
  for (const [name, value] of Object.entries({ ...current, [key]: page })) {
    if (value > 0) query.set(name, String(value));
  }
  const search = query.toString();
  return search ? `${pathname}?${search}` : pathname;
}

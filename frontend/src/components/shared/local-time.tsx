"use client";

import { useSyncExternalStore, type ComponentProps } from "react";
import { formatDate, formatDateTime, formatTime } from "@/lib/shared/format";

export type TimeKind = "date" | "dateTime" | "time";

const FORMATTERS = {
  date: formatDate,
  dateTime: formatDateTime,
  time: formatTime,
} as const;

const SERVER_TIME_ZONE = "UTC";

const subscribeToNothing = () => () => {};

function useMomentText(iso: string, kind: TimeKind | undefined): string {
  return useSyncExternalStore(
    subscribeToNothing,
    () => (kind ? FORMATTERS[kind](iso) : ""),
    () => (kind ? FORMATTERS[kind](iso, SERVER_TIME_ZONE) : ""),
  );
}

type LocalTimeProps = {
  iso: string;
  kind?: TimeKind;
  titleKind?: TimeKind;
} & Omit<ComponentProps<"time">, "dateTime" | "title">;

export function LocalTime({
  iso,
  kind,
  titleKind,
  children,
  ...rest
}: LocalTimeProps) {
  const text = useMomentText(iso, kind);
  const title = useMomentText(iso, titleKind);
  return (
    <time dateTime={iso} title={titleKind ? title : undefined} {...rest}>
      {kind ? text : children}
    </time>
  );
}

type LocalTitledProps = { iso: string; kind?: TimeKind } & Omit<
  ComponentProps<"div">,
  "title"
>;

export function LocalTitled({
  iso,
  kind = "dateTime",
  ...rest
}: LocalTitledProps) {
  const title = useMomentText(iso, kind);
  return <div title={title} {...rest} />;
}

"use client";

import { useState } from "react";
import type { Attachment } from "@/lib/inbox/inbox-api";

type Props = {
  attachment: Attachment;
  alt: string;
};

export function MediaUnavailable() {
  return (
    <span className="rounded-[6px] bg-hover px-3 py-2 text-caption text-secondary">
      Media no longer available
    </span>
  );
}

const IMAGE = "block h-auto max-h-80 w-auto max-w-70 rounded-[6px] bg-hover";
const VIDEO = "block max-h-80 w-70 max-w-full rounded-[6px] bg-hover";

export default function MessageMedia({ attachment, alt }: Props) {
  const [failed, setFailed] = useState(false);
  if (failed) {
    return <MediaUnavailable />;
  }
  if (attachment.kind === "VIDEO") {
    return (
      <video
        src={attachment.url}
        controls
        preload="metadata"
        className={VIDEO}
        onError={() => setFailed(true)}
      />
    );
  }
  return (
    <a
      href={attachment.url}
      target="_blank"
      rel="noopener noreferrer"
      className="block w-fit max-w-full rounded-[6px]"
    >
      <img
        src={attachment.url}
        alt={alt}
        loading="lazy"
        decoding="async"
        referrerPolicy="no-referrer"
        className={IMAGE}
        onError={() => setFailed(true)}
      />
      <span className="sr-only"> (opens in a new tab)</span>
    </a>
  );
}

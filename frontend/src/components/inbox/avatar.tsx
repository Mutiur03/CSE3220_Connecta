"use client";

import { useState } from "react";
import { avatarInitials, avatarTone } from "@/lib/inbox/inbox-view";

type Props = {
  name: string | null;
  src: string | null;
  size?: "sm" | "md";
};

const SIZES = {
  sm: "size-9 text-caption",
  md: "size-12 text-sm",
} as const;

const PIXELS = { sm: 36, md: 48 } as const;

export default function Avatar({ name, src, size = "sm" }: Props) {
  const [failedSrc, setFailedSrc] = useState<string | null>(null);
  const showImage = src !== null && src !== failedSrc;
  const pixels = PIXELS[size];

  return (
    <span
      aria-hidden="true"
      className={`inline-flex shrink-0 items-center justify-center overflow-hidden rounded-full font-medium text-secondary ${SIZES[size]} ${avatarTone(name)}`}
    >
      {showImage ? (
        // eslint-disable-next-line @next/next/no-img-element -- signed, expiring Meta URL: must not go through the image optimizer cache
        <img
          src={src}
          alt=""
          width={pixels}
          height={pixels}
          loading="lazy"
          referrerPolicy="no-referrer"
          className="size-full object-cover"
          onError={() => setFailedSrc(src)}
        />
      ) : (
        avatarInitials(name)
      )}
    </span>
  );
}

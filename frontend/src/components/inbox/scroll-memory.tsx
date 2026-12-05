"use client";

import { useLayoutEffect, useRef, type ReactNode } from "react";

type Props = {
  storageKey: string;
  className?: string;
  children: ReactNode;
};

const CURRENT_ROW = '[aria-current="page"]';

const PLACE_BEFORE_PAINT = `(function(){var b=document.currentScript.parentElement.parentElement.querySelector('[data-scroll-key]');if(!b)return;try{var v=sessionStorage.getItem(b.dataset.scrollKey);if(v!==null&&isFinite(+v))b.scrollTop=+v}catch(e){}var r=b.querySelector('${CURRENT_ROW}');if(r){var a=r.getBoundingClientRect(),c=b.getBoundingClientRect();if(a.top<c.top||a.bottom>c.bottom)b.scrollTop+=a.top-c.top-(c.height-a.height)/2}})()`;

function revealCurrent(box: HTMLElement) {
  const row = box.querySelector<HTMLElement>(CURRENT_ROW);
  if (!row) return;
  const rowRect = row.getBoundingClientRect();
  const boxRect = box.getBoundingClientRect();
  if (rowRect.top >= boxRect.top && rowRect.bottom <= boxRect.bottom) return;
  box.scrollTop +=
    rowRect.top - boxRect.top - (boxRect.height - rowRect.height) / 2;
}

export default function ScrollMemory({
  storageKey,
  className,
  children,
}: Props) {
  const box = useRef<HTMLDivElement>(null);

  useLayoutEffect(() => {
    const element = box.current;
    if (!element) return;
    try {
      const stored = sessionStorage.getItem(storageKey);
      if (stored !== null && Number.isFinite(Number(stored))) {
        element.scrollTop = Number(stored);
      }
    } catch {}
    revealCurrent(element);
  }, [storageKey]);

  return (
    <div
      ref={box}
      data-scroll-key={storageKey}
      className={className}
      onScroll={(event) => {
        try {
          sessionStorage.setItem(
            storageKey,
            String(event.currentTarget.scrollTop),
          );
        } catch {}
      }}
    >
      {children}
    </div>
  );
}

export function ScrollPlacement() {
  return (
    <div
      hidden
      dangerouslySetInnerHTML={{
        __html: `<script>${PLACE_BEFORE_PAINT}</script>`,
      }}
    />
  );
}

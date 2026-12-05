"use client";

import { useRouter } from "next/navigation";
import { useEffect } from "react";

export const AUTO_REFRESH_MS = 30_000;

export default function AutoRefresh() {
  const router = useRouter();

  useEffect(() => {
    let lastRefresh = Date.now();
    const refresh = () => {
      if (document.querySelector('[aria-busy="true"]')) return;
      lastRefresh = Date.now();
      router.refresh();
    };
    const tick = () => {
      if (document.visibilityState === "visible") refresh();
    };
    const onVisible = () => {
      if (
        document.visibilityState === "visible" &&
        Date.now() - lastRefresh > AUTO_REFRESH_MS
      ) {
        refresh();
      }
    };
    const timer = setInterval(tick, AUTO_REFRESH_MS);
    document.addEventListener("visibilitychange", onVisible);
    return () => {
      clearInterval(timer);
      document.removeEventListener("visibilitychange", onVisible);
    };
  }, [router]);

  return null;
}

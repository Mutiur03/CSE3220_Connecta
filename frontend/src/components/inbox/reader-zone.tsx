"use client";

import { useEffect } from "react";
import { usePathname, useRouter, useSearchParams } from "next/navigation";

export default function ReaderZone() {
  const router = useRouter();
  const pathname = usePathname();
  const searchParams = useSearchParams();
  const hasZone = searchParams.has("zone");

  useEffect(() => {
    if (hasZone) return;
    const query = new URLSearchParams(searchParams);
    query.set("zone", Intl.DateTimeFormat().resolvedOptions().timeZone);
    router.replace(`${pathname}?${query}`, { scroll: false });
  }, [hasZone, pathname, router, searchParams]);

  return null;
}

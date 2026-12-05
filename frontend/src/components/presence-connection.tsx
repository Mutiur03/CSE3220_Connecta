"use client";

import { useRouter } from "next/navigation";
import { useEffect } from "react";
import { subscribeRealtime } from "@/lib/realtime-hub";

export default function PresenceConnection({ orgId }: { orgId: string }) {
  const router = useRouter();

  useEffect(
    () =>
      subscribeRealtime(orgId, {
        onUnauthorized: () => router.refresh(),
      }),
    [orgId, router],
  );

  return null;
}

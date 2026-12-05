import type { ReactNode } from "react";
import PresenceConnection from "@/components/realtime/presence-connection";
import { isUuid } from "@/lib/org/org-validation";

export default async function OrganizationLayout({
  children,
  params,
}: {
  children: ReactNode;
  params: Promise<{ id: string }>;
}) {
  const { id } = await params;
  return (
    <>
      {isUuid(id) && <PresenceConnection orgId={id} />}
      {children}
    </>
  );
}

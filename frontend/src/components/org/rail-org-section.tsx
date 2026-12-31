"use client";

import { usePathname } from "next/navigation";
import { selectCurrentOrganization } from "@/lib/org/current-org";
import type { OrgRole } from "@/lib/org/org-permissions";
import {
  ArchiveIcon,
  ChartIcon,
  InboxIcon,
  PackageIcon,
  PlugIcon,
  ReceiptIcon,
  TagIcon,
  UsersIcon,
} from "../shared/icons";
import RailLink from "./rail-link";

type RailOrganization = { id: string; name: string; callerRole: OrgRole };

export default function RailOrgSection({
  organizations,
  remembered,
}: {
  organizations: RailOrganization[];
  remembered?: string;
}) {
  const current = selectCurrentOrganization(
    organizations,
    usePathname(),
    remembered,
  );
  if (!current) return null;

  return (
    <div
      role="group"
      aria-label={current.name}
      className="flex flex-col gap-0.5"
    >
      <p className="truncate px-2.5 pt-2 text-caption text-secondary">
        {current.name}
      </p>
      <RailLink href={`/organizations/${current.id}/inbox`} label="Inbox">
        <InboxIcon />
      </RailLink>
      <RailLink href={`/organizations/${current.id}/orders`} label="Orders">
        <ReceiptIcon />
      </RailLink>
      <RailLink href={`/organizations/${current.id}/products`} label="Products">
        <PackageIcon />
      </RailLink>
      <RailLink
        href={`/organizations/${current.id}/categories`}
        label="Categories"
      >
        <TagIcon />
      </RailLink>
      <RailLink
        href={`/organizations/${current.id}/inventory`}
        label="Inventory"
      >
        <ArchiveIcon />
      </RailLink>
      <RailLink href={`/organizations/${current.id}/team`} label="Team">
        <UsersIcon />
      </RailLink>
      {current.callerRole === "ADMIN" && (
        <RailLink
          href={`/organizations/${current.id}/analytics`}
          label="Analytics"
        >
          <ChartIcon />
        </RailLink>
      )}
      <RailLink
        href={`/organizations/${current.id}/integrations`}
        label="Integrations"
      >
        <PlugIcon />
      </RailLink>
    </div>
  );
}

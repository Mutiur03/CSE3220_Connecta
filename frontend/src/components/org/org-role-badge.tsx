import { ROLE_LABELS, type OrgRole } from "@/lib/org/org-permissions";
import { Badge } from "../ui/badge";
import type { BadgeTone } from "../ui/classes";

export const ROLE_BADGE_TONE: Record<OrgRole, BadgeTone> = {
  ADMIN: "accent",
  AGENT: "neutral",
};

export default function OrgRoleBadge({ role }: { role: OrgRole }) {
  return <Badge tone={ROLE_BADGE_TONE[role]}>{ROLE_LABELS[role]}</Badge>;
}

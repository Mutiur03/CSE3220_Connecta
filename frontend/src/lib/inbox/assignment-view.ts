import type { AssignmentRecord, MemberAvailability } from "./assignment-api";

export const presenceLabel = (member: Pick<MemberAvailability, "online">) =>
  member.online === true ? "Online" : "Offline";

export const holdsChatsOffline = (
  member: Pick<MemberAvailability, "online" | "openConversations">,
) => member.online !== true && member.openConversations > 0;

export const UNASSIGNED = "";

export function memberOptionLabel(member: MemberAvailability): string {
  const parts = [presenceLabel(member), `${member.openConversations} open`];
  if (member.assignable !== true) parts.push("not assignable");
  return `${member.name} (${parts.join(", ")})`;
}

export function assigneeBadgeLabel(
  assignee: { membershipId: string; name: string },
  team: MemberAvailability[] | null,
): string {
  const member = team?.find((m) => m.membershipId === assignee.membershipId);
  const offline = member !== undefined && member.online !== true;
  return `Assigned to ${assignee.name}${offline ? " · offline" : ""}`;
}

export function historyLine(record: AssignmentRecord): string {
  const to = record.to?.name;
  const from = record.from?.name;
  const move = to
    ? from
      ? `Moved from ${from} to ${to}`
      : `Assigned to ${to}`
    : from
      ? `Unassigned from ${from}`
      : "Unassigned";
  const by =
    record.source === "AUTO_ROUND_ROBIN"
      ? "automatically"
      : record.assignedBy
        ? `by ${record.assignedBy.name}`
        : "manually";
  return `${move} ${by}`;
}

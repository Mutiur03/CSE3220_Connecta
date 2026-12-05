import { request } from "../shared/api";
import type { Page } from "../org/org-api";

export type MemberAvailability = {
  membershipId: string;
  userId: string;
  email: string;
  name: string;
  role: "ADMIN" | "AGENT";
  assignable: boolean;
  online: boolean;
  openConversations: number;
};

export type Assignee = {
  membershipId: string;
  userId: string;
  name: string;
};

export type AssignmentSource = "MANUAL" | "AUTO_ROUND_ROBIN";

type HistoryPerson = {
  membershipId: string | null;
  userId: string;
  name: string;
};

export type AssignmentRecord = {
  id: string;
  from: HistoryPerson | null;
  to: HistoryPerson | null;
  assignedBy: HistoryPerson | null;
  source: AssignmentSource;
  createdAt: string;
};

const orgPath = (orgId: string) =>
  `/api/organizations/${encodeURIComponent(orgId)}`;
const conversationPath = (orgId: string, conversationId: string) =>
  `${orgPath(orgId)}/conversations/${encodeURIComponent(conversationId)}`;

export const listAvailability = (
  accessToken: string,
  orgId: string,
  page: number,
  size: number,
) =>
  request<Page<MemberAvailability>>(
    `${orgPath(orgId)}/availability?page=${page}&size=${size}`,
    { accessToken },
  );

export const setAssignable = (
  accessToken: string,
  orgId: string,
  membershipId: string,
  assignable: boolean,
) =>
  request<{ membershipId: string; assignable: boolean }>(
    `${orgPath(orgId)}/members/${encodeURIComponent(membershipId)}/assignable`,
    { method: "PUT", body: { assignable }, accessToken },
  );

export const listAssignments = (
  accessToken: string,
  orgId: string,
  conversationId: string,
  page: number,
  size: number,
) =>
  request<Page<AssignmentRecord>>(
    `${conversationPath(orgId, conversationId)}/assignments?page=${page}&size=${size}`,
    { accessToken },
  );

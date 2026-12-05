import { request } from "../shared/api";
import type { InboxChannel } from "../inbox/inbox-view";
import type { OrgRole } from "../org/org-permissions";

export type AnalyticsRange = { from: string; to: string; zone: string };

export type ConversationAnalytics = AnalyticsRange & {
  started: number;
  startedPerDay: { date: string; count: number }[];
  startedPerChannel: { channel: InboxChannel; count: number }[];
  statusNow: { open: number; closed: number };
  messagesReceived: number;
  messagesSent: number;
  medianFirstResponseSeconds: number | null;
  unanswered: number;
};

export type AgentAnalytics = {
  membershipId: string;
  name: string;
  role: OrgRole;
  assigned: number;
  resolved: number;
  openNow: number;
  repliesSent: number;
  availableSeconds: number;
  medianFirstResponseSeconds: number | null;
};

export type AgentAnalyticsPage = AnalyticsRange & {
  content: AgentAnalytics[];
  page: number;
  size: number;
  totalElements: number;
};

const analyticsPath = (
  orgId: string,
  report: "conversations" | "agents",
  query: Record<string, string | number>,
) =>
  `/api/organizations/${encodeURIComponent(orgId)}/analytics/${report}?${new URLSearchParams(
    Object.entries(query).map(([key, value]) => [key, String(value)]),
  )}`;

export const getConversationAnalytics = (
  accessToken: string,
  orgId: string,
  range: AnalyticsRange,
) =>
  request<ConversationAnalytics>(analyticsPath(orgId, "conversations", range), {
    accessToken,
  });

export const getAgentAnalytics = (
  accessToken: string,
  orgId: string,
  range: AnalyticsRange,
  page: number,
  size: number,
) =>
  request<AgentAnalyticsPage>(
    analyticsPath(orgId, "agents", { ...range, page, size }),
    { accessToken },
  );

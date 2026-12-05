import { request } from "../shared/api";

export type AvailabilityDay = { date: string; availableSeconds: number };

export type MemberAvailabilityReport = {
  membershipId: string;
  userId: string;
  name: string;
  role: "ADMIN" | "AGENT";
  totalSeconds: number;
  days: AvailabilityDay[];
};

export type AvailabilityReport = {
  from: string;
  to: string;
  content: MemberAvailabilityReport[];
  page: number;
  size: number;
  totalElements: number;
};

export const getAvailabilityReport = (
  accessToken: string,
  orgId: string,
  from: string,
  to: string,
  size: number,
) =>
  request<AvailabilityReport>(
    `/api/organizations/${encodeURIComponent(orgId)}/availability/report?from=${from}&to=${to}&page=0&size=${size}`,
    { accessToken },
  );

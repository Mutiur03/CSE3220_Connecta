import { cache } from "react";
import { notFound } from "next/navigation";
import { ApiError } from "@/lib/shared/api";
import { getOrganization } from "@/lib/org/org-api";
import { isUuid } from "@/lib/org/org-validation";
import {
  getAccessToken,
  getCurrentUser,
  redirectOnUnauthorized,
} from "@/lib/auth/session";

const isNotFound = (error: unknown) =>
  error instanceof ApiError && error.status === 404;

// eslint-disable-next-line @typescript-eslint/no-unused-vars
export const loadSession = cache(async (orgId: string) => {
  const user = await getCurrentUser();
  const accessToken = await getAccessToken();
  return { user, accessToken };
});

export const findOrganization = cache(async (orgId: string) => {
  if (!isUuid(orgId)) return undefined;
  const { accessToken } = await loadSession(orgId);
  return getOrganization(accessToken, orgId).catch((error: unknown) => {
    if (isNotFound(error)) return undefined;
    return redirectOnUnauthorized(error);
  });
});

export const loadOrganization = cache(async (orgId: string) => {
  const organization = await findOrganization(orgId);
  if (!organization) notFound();
  return organization;
});

export function notFoundOnMissing<T>(request: Promise<T>): Promise<T> {
  return request.catch((error: unknown) => {
    if (isNotFound(error)) notFound();
    return redirectOnUnauthorized(error);
  });
}

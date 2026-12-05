import { request } from "../shared/api";
import type { Page } from "../org/org-api";

export type MetaConnection = {
  connected: boolean;
  connectedAt: string | null;
  expiresAt: string | null;
};

export type MetaAvailablePage = {
  pageId: string;
  name: string;
  connected: boolean;
};

export type HistoryImportError = "PERMISSION" | "FETCH";

export type MetaConnectedPage = {
  id: string;
  pageId: string;
  name: string;
  connectedAt: string;
  historyImportError: HistoryImportError | null;
  historyImportFailedAt: string | null;
  lastWebhookAt: string | null;
  webhookSubscriptionFailedAt: string | null;
  lastSyncedAt: string | null;
  tokenInvalidAt: string | null;
};

export type MetaInstagramAccount = {
  id: string;
  externalAccountId: string;
  username: string | null;
  connectedAt: string;
  historyImportError: HistoryImportError | null;
  historyImportFailedAt: string | null;
  lastWebhookAt: string | null;
  webhookSubscriptionFailedAt: string | null;
  lastSyncedAt: string | null;
  tokenExpiresAt: string | null;
  tokenInvalidAt: string | null;
};

const metaPath = (orgId: string) =>
  `/api/organizations/${encodeURIComponent(orgId)}/meta`;

export const getMetaConnection = (accessToken: string, orgId: string) =>
  request<MetaConnection>(`${metaPath(orgId)}/authorization`, { accessToken });

export const startMetaConnection = (accessToken: string, orgId: string) =>
  request<{ authorizationUrl: string }>(`${metaPath(orgId)}/authorization`, {
    method: "POST",
    accessToken,
  });

export const listAvailablePages = (accessToken: string, orgId: string) =>
  request<MetaAvailablePage[]>(`${metaPath(orgId)}/pages/available`, {
    accessToken,
  });

export const listConnectedPages = (
  accessToken: string,
  orgId: string,
  page: number,
  size: number,
) =>
  request<Page<MetaConnectedPage>>(
    `${metaPath(orgId)}/pages?page=${page}&size=${size}`,
    { accessToken },
  );

export const connectPages = (
  accessToken: string,
  orgId: string,
  pageIds: string[],
) =>
  request<MetaConnectedPage[]>(`${metaPath(orgId)}/pages`, {
    method: "POST",
    body: { pageIds },
    accessToken,
  });

export const startInstagramConnection = (accessToken: string, orgId: string) =>
  request<{ authorizationUrl: string }>(`${metaPath(orgId)}/instagram`, {
    method: "POST",
    accessToken,
  });

export const disconnectPage = (
  accessToken: string,
  orgId: string,
  connectionId: string,
) =>
  request<void>(
    `${metaPath(orgId)}/pages/${encodeURIComponent(connectionId)}`,
    { method: "DELETE", accessToken },
  );

export const disconnectInstagramAccount = (
  accessToken: string,
  orgId: string,
  connectionId: string,
) =>
  request<void>(
    `${metaPath(orgId)}/instagram/${encodeURIComponent(connectionId)}`,
    { method: "DELETE", accessToken },
  );

export const listInstagramAccounts = (
  accessToken: string,
  orgId: string,
  page: number,
  size: number,
) =>
  request<Page<MetaInstagramAccount>>(
    `${metaPath(orgId)}/instagram?page=${page}&size=${size}`,
    { accessToken },
  );

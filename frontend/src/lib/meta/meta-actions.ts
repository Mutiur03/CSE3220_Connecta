"use server";

import { revalidatePath } from "next/cache";
import { redirect } from "next/navigation";
import { actionErrorMessage } from "../org/org-errors";
import type { OrgActionState } from "../org/org-actions";
import * as metaApi from "./meta-api";
import { getAccessToken } from "../auth/session";
import { parsePageIds } from "./meta-view";

const integrationsPath = (orgId: string) =>
  `/organizations/${orgId}/integrations`;

export async function startFacebookConnection(
  orgId: string,
): Promise<OrgActionState> {
  const accessToken = await getAccessToken(integrationsPath(orgId));
  let authorizationUrl: string;
  try {
    ({ authorizationUrl } = await metaApi.startMetaConnection(
      accessToken,
      orgId,
    ));
  } catch (error) {
    return { message: actionErrorMessage(error) };
  }
  redirect(authorizationUrl);
}

export async function startInstagramConnection(
  orgId: string,
): Promise<OrgActionState> {
  const accessToken = await getAccessToken(integrationsPath(orgId));
  let authorizationUrl: string;
  try {
    ({ authorizationUrl } = await metaApi.startInstagramConnection(
      accessToken,
      orgId,
    ));
  } catch (error) {
    return { message: actionErrorMessage(error) };
  }
  redirect(authorizationUrl);
}

export async function connectPagesAction(
  orgId: string,
  _previous: OrgActionState,
  formData: FormData,
): Promise<OrgActionState> {
  const pageIds = parsePageIds(formData.getAll("pageId"));
  if (pageIds.length === 0)
    return { message: "Choose at least one Page to connect." };

  const accessToken = await getAccessToken(integrationsPath(orgId));
  try {
    const connected = await metaApi.connectPages(accessToken, orgId, pageIds);
    revalidatePath(integrationsPath(orgId));
    return {
      notice:
        connected.length === 1
          ? "1 Page connected."
          : `${connected.length} Pages connected.`,
    };
  } catch (error) {
    return { message: actionErrorMessage(error) };
  }
}

export async function disconnectChannelAction(
  orgId: string,
  channel: "page" | "instagram",
  connectionId: string,
): Promise<OrgActionState> {
  const accessToken = await getAccessToken(integrationsPath(orgId));
  const disconnect =
    channel === "page"
      ? metaApi.disconnectPage
      : metaApi.disconnectInstagramAccount;
  try {
    await disconnect(accessToken, orgId, connectionId);
  } catch (error) {
    return { message: actionErrorMessage(error) };
  }
  revalidatePath(integrationsPath(orgId));
  return {};
}

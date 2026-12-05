"use server";

import { revalidatePath } from "next/cache";
import { ApiError } from "../shared/api";
import { actionErrorMessage } from "../org/org-errors";
import type { OrgActionState } from "../org/org-actions";
import { getAccessToken } from "./session";
import * as sessionApi from "./session-api";

const SESSIONS_PAGE = "/settings";

async function attempt(
  call: (accessToken: string) => Promise<void>,
): Promise<OrgActionState> {
  const accessToken = await getAccessToken(SESSIONS_PAGE);
  try {
    await call(accessToken);
  } catch (error) {
    if (!(error instanceof ApiError && error.status === 404)) {
      return { message: actionErrorMessage(error) };
    }
  }
  revalidatePath(SESSIONS_PAGE);
  return {};
}

export async function revokeSession(
  sessionId: string,
): Promise<OrgActionState> {
  return attempt((token) => sessionApi.revokeSession(token, sessionId));
}

export async function revokeOtherSessions(): Promise<OrgActionState> {
  return attempt((token) => sessionApi.revokeOtherSessions(token));
}

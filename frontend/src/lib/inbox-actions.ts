"use server";

import { revalidatePath } from "next/cache";
import { ApiError } from "./api";
import { attachmentErrorMessage, attachmentProblem } from "./attachment-rules";
import { sendAttachment } from "./inbox-api";
import { actionErrorMessage } from "./org-errors";
import type { OrgActionState } from "./org-actions";
import { getAccessToken } from "./session";

const threadPath = (orgId: string, conversationId: string) =>
  `/organizations/${orgId}/inbox/${conversationId}`;

/** Sends one file as its own message. The file is checked again here: the browser's check can be skipped. */
export async function sendAttachmentAction(
  orgId: string,
  conversationId: string,
  _previous: OrgActionState,
  formData: FormData,
): Promise<OrgActionState> {
  const file = formData.get("file");
  if (!(file instanceof File)) return { message: "Choose a file to send." };
  const problem = attachmentProblem(file);
  if (problem) return { message: problem };
  const path = threadPath(orgId, conversationId);
  const accessToken = await getAccessToken(path);
  try {
    await sendAttachment(accessToken, orgId, conversationId, file);
  } catch (error) {
    const status = error instanceof ApiError ? error.status : undefined;
    return {
      message: attachmentErrorMessage(status, actionErrorMessage(error)),
    };
  }
  revalidatePath(path);
  revalidatePath(`/organizations/${orgId}/inbox`);
  return {};
}

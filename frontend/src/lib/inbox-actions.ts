"use server";

import { revalidatePath } from "next/cache";
import { redirect } from "next/navigation";
import { cookies } from "next/headers";
import { ApiError } from "./api";
import { attachmentErrorMessage, attachmentProblem } from "./attachment-rules";
import {
  CONVERSATION_STATUSES,
  MESSAGE_MAX_LENGTH,
  fetchUnreadCount,
  sendAttachment,
  sendMessage,
  updateConversationStatus,
  updateReadState,
  type ConversationStatus,
} from "./inbox-api";
import { actionErrorMessage } from "./org-errors";
import type { OrgActionState } from "./org-actions";
import { getAccessToken } from "./session";
import { ACCESS_COOKIE } from "./session-cookies";

const threadPath = (orgId: string, conversationId: string) =>
  `/organizations/${orgId}/inbox/${conversationId}`;

/** Closes or reopens a conversation. The thread and the list both show the status, so both refresh. */
export async function setConversationStatusAction(
  orgId: string,
  conversationId: string,
  status: ConversationStatus,
): Promise<OrgActionState> {
  if (!CONVERSATION_STATUSES.includes(status)) {
    return { message: "Unknown status." };
  }
  const path = threadPath(orgId, conversationId);
  const accessToken = await getAccessToken(path);
  try {
    await updateConversationStatus(accessToken, orgId, conversationId, status);
  } catch (error) {
    return { message: actionErrorMessage(error) };
  }
  revalidatePath(path);
  revalidatePath(`/organizations/${orgId}/inbox`);
  return {};
}

/** A failed send keeps its backend wording: a 502 ("Meta could not deliver ... Try again.") is safe to show. */
const sendErrorMessage = (error: unknown) =>
  error instanceof ApiError && error.status === 502
    ? error.message
    : actionErrorMessage(error);

/** Queues a reply. On failure the typed text is echoed back so the agent can retry. */
export async function sendMessageAction(
  orgId: string,
  conversationId: string,
  _previous: OrgActionState,
  formData: FormData,
): Promise<OrgActionState> {
  const text = String(formData.get("text") ?? "").trim();
  if (!text)
    return { errors: { text: "Write a message first." }, values: { text } };
  if (text.length > MESSAGE_MAX_LENGTH) {
    return {
      errors: {
        text: `Keep the message under ${MESSAGE_MAX_LENGTH} characters.`,
      },
      values: { text },
    };
  }
  const path = threadPath(orgId, conversationId);
  const accessToken = await getAccessToken(path);
  try {
    await sendMessage(accessToken, orgId, conversationId, text);
  } catch (error) {
    return { message: sendErrorMessage(error), values: { text } };
  }
  // No revalidation: the saved message reaches open pages through the realtime event, and the thread already
  // shows it. Re-rendering the page here made every send wait for it, so quick replies queued behind each other.
  return {};
}

/** Sends an earlier message's text again as a new message; the original is never edited. */
export async function resendMessageAction(
  orgId: string,
  conversationId: string,
  text: string,
): Promise<OrgActionState> {
  const form = new FormData();
  form.set("text", text);
  const result = await sendMessageAction(orgId, conversationId, {}, form);
  const message = result.message ?? result.errors?.text;
  return message ? { message } : {};
}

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

/**
 * Marks an opened conversation read, so its row loses the unread dot. Best effort: a failure leaves the dot,
 * and the next open tries again, so the result is returned for the caller to ignore.
 */
export async function markConversationReadAction(
  orgId: string,
  conversationId: string,
): Promise<OrgActionState> {
  const path = threadPath(orgId, conversationId);
  const accessToken = await getAccessToken(path);
  try {
    await updateReadState(accessToken, orgId, conversationId, false);
  } catch (error) {
    return { message: actionErrorMessage(error) };
  }
  revalidatePath(`/organizations/${orgId}/inbox`, "layout");
  return {};
}

/** Marks the conversation unread and leaves it, the way a mail client does, so opening it does not undo that. */
export async function markConversationUnreadAction(
  orgId: string,
  conversationId: string,
): Promise<OrgActionState> {
  const accessToken = await getAccessToken(threadPath(orgId, conversationId));
  try {
    await updateReadState(accessToken, orgId, conversationId, true);
  } catch (error) {
    return { message: actionErrorMessage(error) };
  }
  revalidatePath(`/organizations/${orgId}/inbox`, "layout");
  redirect(`/organizations/${orgId}/inbox`);
}

/**
 * The organization's unread count for the tab title, or null when it cannot be read. Background work: unlike
 * the other actions it never redirects, so a signed-out or failing call just leaves the title as it was.
 */
export async function unreadCountAction(orgId: string): Promise<number | null> {
  const accessToken = (await cookies()).get(ACCESS_COOKIE)?.value;
  if (!accessToken) return null;
  try {
    return await fetchUnreadCount(accessToken, orgId);
  } catch {
    return null;
  }
}

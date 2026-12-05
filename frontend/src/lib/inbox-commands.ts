// The inbox's reads and changes after the first page load, run in the browser over the live socket (no server
// action, no HTTP request through Next). Each wraps one backend socket command; see README "Realtime".

import type { Message } from "./inbox-api";
import type {
  Conversation,
  ConversationDetail,
  ConversationStatus,
} from "./inbox-api";
import { apiStatus, type InboxFilters } from "./inbox-view";
import type { Page } from "./org-api";
import type { OrgActionState } from "./org-actions";
import { isUuid } from "./org-validation";
import { UNASSIGNED } from "./assignment-view";
import type {
  ShareProductPreview,
  ShareSearchResult,
} from "./product-share-api";
import { MESSAGE_MAX_LENGTH, withAttachments } from "./inbox-api";
import { commandErrorMessage, runCommand } from "./realtime-command";
import { apiBaseUrl } from "./api";
import { attachmentErrorMessage, attachmentProblem } from "./attachment-rules";

/** The slot a file was put into, ready for a socket send to name; or why it could not be put. */
export type UploadResult =
  | { uploadId: string; message?: undefined }
  | { uploadId?: undefined; message: string };

const UPLOAD_FAILED = "The file did not upload. Try again.";

/**
 * Puts one file where the next socket send can name it: the socket gives a slot for this conversation, then the
 * browser sends the bytes straight to the backend (a socket frame is too small for a file). Nothing is sent yet.
 */
export async function uploadAttachment(
  orgId: string,
  conversationId: string,
  file: File,
): Promise<UploadResult> {
  const problem = attachmentProblem(file);
  if (problem) return { message: problem };
  let uploadId: string;
  try {
    ({ uploadId } = await runCommand<{ uploadId: string }>(
      orgId,
      "attachments.upload-slot",
      { conversationId },
    ));
  } catch (error) {
    return { message: commandErrorMessage(error) };
  }
  const body = new FormData();
  body.append("file", file);
  try {
    const res = await fetch(
      `${apiBaseUrl()}/api/realtime/uploads/${encodeURIComponent(uploadId)}`,
      {
        method: "PUT",
        body,
      },
    );
    if (!res.ok)
      return { message: attachmentErrorMessage(res.status, UPLOAD_FAILED) };
  } catch {
    return { message: UPLOAD_FAILED };
  }
  return { uploadId };
}

/** What the picker's search and preview hand back: the data, or a message for the dialog's alert. */
export type ShareLookup<T> =
  { data: T; message?: undefined } | { data?: undefined; message: string };

/** Runs a change and turns a refusal into the form state the existing forms show. */
async function change(
  run: () => Promise<unknown>,
  notice?: string,
): Promise<OrgActionState> {
  try {
    await run();
    return notice ? { notice } : {};
  } catch (error) {
    return { message: commandErrorMessage(error) };
  }
}

async function lookup<T>(run: () => Promise<T>): Promise<ShareLookup<T>> {
  try {
    return { data: await run() };
  } catch (error) {
    return { message: commandErrorMessage(error) };
  }
}

export const setConversationStatus = (
  orgId: string,
  conversationId: string,
  status: ConversationStatus,
) =>
  change(() =>
    runCommand(orgId, "conversation.status", { conversationId, status }),
  );

export const setReadState = (
  orgId: string,
  conversationId: string,
  unread: boolean,
) =>
  change(() =>
    runCommand(orgId, "conversation.read-state", { conversationId, unread }),
  );

/** Assigns, reassigns or (empty choice) unassigns; a form action for `useActionState`. */
export async function assignConversation(
  orgId: string,
  conversationId: string,
  _previous: OrgActionState,
  formData: FormData,
): Promise<OrgActionState> {
  const choice = String(formData.get("membershipId") ?? UNASSIGNED).trim();
  if (choice !== UNASSIGNED && !isUuid(choice)) {
    return { errors: { membershipId: "Choose a member from the list." } };
  }
  const membershipId = choice === UNASSIGNED ? null : choice;
  return change(
    () =>
      runCommand(orgId, "conversation.assign", {
        conversationId,
        membershipId,
      }),
    membershipId ? "Assignee saved." : "Unassigned.",
  );
}

/** The unread count for the tab title, or null when it cannot be read (the title then stays as it was). */
export const fetchUnreadCount = (orgId: string): Promise<number | null> =>
  runCommand<{ count: number }>(orgId, "conversations.unread-count").then(
    (result) => result.count,
    () => null,
  );

/** The command's arguments for one list page: the tab becomes the status filter, as on the server page. */
const listArgs = (filters: InboxFilters, page: number, size: number) => ({
  channel: filters.channel ?? null,
  q: filters.q ?? null,
  status: apiStatus(filters.tab) ?? null,
  assignee: filters.assignee?.toUpperCase() ?? null,
  page,
  size,
});

export const listConversations = (
  orgId: string,
  filters: InboxFilters,
  page: number,
  size: number,
) =>
  runCommand<Page<Conversation>>(
    orgId,
    "conversations.list",
    listArgs(filters, page, size),
  ).then((result) => ({
    ...result,
    content: result.content.map((c) => ({
      ...c,
      assignee: c.assignee ?? null,
    })),
  }));

export const countUnassigned = (orgId: string, filters: InboxFilters) =>
  runCommand<Page<Conversation>>(
    orgId,
    "conversations.list",
    listArgs({ ...filters, assignee: "none" }, 0, 1),
  ).then((result) => result.totalElements);

export const getConversation = (orgId: string, conversationId: string) =>
  runCommand<ConversationDetail>(orgId, "conversation.get", { conversationId });

export const listMessages = (
  orgId: string,
  conversationId: string,
  page: number,
  size: number,
) =>
  runCommand<Page<Message>>(orgId, "messages.list", {
    conversationId,
    page,
    size,
  }).then((result) => ({
    ...result,
    content: result.content.map(withAttachments(orgId)),
  }));

export const searchShareProducts = (
  orgId: string,
  conversationId: string,
  query: string,
) =>
  lookup(() =>
    runCommand<ShareSearchResult>(orgId, "products.search", {
      conversationId,
      q: query.trim(),
    }),
  );

export const previewProductShare = (
  orgId: string,
  conversationId: string,
  productId: string,
) =>
  lookup(() =>
    runCommand<ShareProductPreview>(orgId, "products.preview", {
      conversationId,
      productId,
    }),
  );

/** Sends the (possibly edited) text and the product's image. On failure the text is echoed back. */
export async function sendProductShare(
  orgId: string,
  conversationId: string,
  _previous: OrgActionState,
  formData: FormData,
): Promise<OrgActionState> {
  const productId = String(formData.get("productId") ?? "");
  const text = String(formData.get("text") ?? "").trim();
  if (!productId) return { message: "Choose a product first." };
  if (!text)
    return { errors: { text: "Write a message first." }, values: { text } };
  if (text.length > MESSAGE_MAX_LENGTH)
    return {
      errors: {
        text: `Keep the message under ${MESSAGE_MAX_LENGTH} characters.`,
      },
      values: { text },
    };
  const result = await change(() =>
    runCommand(orgId, "products.share", { conversationId, productId, text }),
  );
  return result.message ? { ...result, values: { text } } : result;
}

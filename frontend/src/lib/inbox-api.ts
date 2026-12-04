import { request } from "./api";
import type { Assignee } from "./assignment-api";
import type { Page } from "./org-api";
import {
  apiStatus,
  inboxListQuery,
  type InboxChannel,
  type InboxFilters,
} from "./inbox-view";

export type Conversation = {
  id: string;
  channel: InboxChannel;
  status: ConversationStatus;
  /** A customer wrote since a member last read it. */
  unread: boolean;
  participantName: string | null;
  /** Meta picture link (https, signed, may expire) or null. */
  avatarUrl: string | null;
  lastMessagePreview: string | null;
  /** ISO instant of the newest message. */
  lastMessageAt: string | null;
  /** The member holding it, or null when unassigned. */
  assignee: ListAssignee | null;
};

export type ListAssignee = Assignee & { online: boolean };

/** An older backend sends no `assignee`; read that as unassigned. */
const withAssignee = (conversation: Conversation): Conversation => ({
  ...conversation,
  assignee: conversation.assignee ?? null,
});

/** One page of the list. The tab becomes the API's status filter (Open by default, none for All). */
export function listConversations(
  accessToken: string,
  orgId: string,
  filters: InboxFilters,
  page: number,
  size: number,
) {
  const query = new URLSearchParams(
    inboxListQuery({ ...filters, tab: undefined }, page, size),
  );
  const status = apiStatus(filters.tab);
  if (status) query.set("status", status);
  return request<Page<Conversation>>(
    `/api/organizations/${encodeURIComponent(orgId)}/conversations?${query}`,
    { accessToken },
  ).then((result) => ({
    ...result,
    content: result.content.map(withAssignee),
  }));
}

/** How many conversations nobody holds, under the other filters. */
export const countUnassigned = (
  accessToken: string,
  orgId: string,
  filters: InboxFilters,
) =>
  listConversations(
    accessToken,
    orgId,
    { ...filters, assignee: "none" },
    0,
    1,
  ).then((result) => result.totalElements);

export const CONVERSATION_STATUSES = ["OPEN", "CLOSED"] as const;
export type ConversationStatus = (typeof CONVERSATION_STATUSES)[number];

export type Participant = {
  id: string;
  externalId: string;
  displayName: string | null;
  /** Meta picture link (https, signed, may expire) or null. */
  avatarUrl: string | null;
};

export type ConversationDetail = {
  id: string;
  organizationId: string;
  channel: InboxChannel;
  status: ConversationStatus;
  unread: boolean;
  participants: Participant[];
  /** The member handling it, or null when unassigned. */
  assignee: Assignee | null;
  lastMessageAt: string | null;
  createdAt: string;
  updatedAt: string;
  /** Whether Meta lets the team reply now: within 24 hours, with the Human Agent tag, or not at all. */
  replyEligibility: ReplyEligibility;
  /** ISO instant the current reply window ends; null when no reply is allowed. */
  replyWindowEndsAt: string | null;
  /** Whether the connection behind the conversation works; OK also when it is unknown. */
  channelHealth: ChannelHealth;
};

export type ChannelHealth = "OK" | "RECONNECT_NEEDED" | "SUBSCRIPTION_FAILED";

export type ReplyEligibility =
  "STANDARD" | "HUMAN_AGENT" | "CLOSED" | "NO_CUSTOMER_MESSAGE";

export type MessageStatus =
  "QUEUED" | "SENDING" | "UNCERTAIN" | "SENT" | "DELIVERED" | "READ" | "FAILED";
export type FailureReason =
  "WINDOW_CLOSED" | "SEND_FAILED" | "TOKEN_INVALID" | "RETRIES_EXHAUSTED";

export type Message = {
  id: string;
  direction: "INBOUND" | "OUTBOUND";
  text: string | null;
  /** ISO instant. */
  sentAt: string;
  senderId: string | null;
  senderName: string | null;
  /** Meaningful for outbound only; absent (older backend) reads as SENT. */
  status?: MessageStatus;
  /** Why a FAILED message was refused. */
  failureReason?: FailureReason | null;
  /** Media the customer or agent sent. Empty for plain text. */
  attachments: Attachment[];
};

/** LINK is a shared Instagram post or story mention: `url` is the instagram.com page, `fileName` its title. */
export type AttachmentKind = "IMAGE" | "VIDEO" | "AUDIO" | "FILE" | "LINK";

export type Attachment = {
  id: string;
  kind: AttachmentKind;
  /** Where the browser loads it: our member route for a file we hold, else Meta's link (signed, expires). */
  url: string;
  fileName: string | null;
  contentType: string | null;
  /** False for Meta media we never copied that is past the copy window: its link has expired. */
  available: boolean;
};

/**
 * An attachment as the backend sends it: `fileId` for a file it holds (then `url` is null), else `url`. An older
 * backend sends no `available`; read that as available.
 */
type AttachmentPayload = Omit<Attachment, "url" | "available"> & {
  url: string | null;
  fileId?: string | null;
  available?: boolean;
};

type MessagePayload = Omit<Message, "attachments"> & {
  attachments?: AttachmentPayload[];
};

/**
 * The same-origin route that streams one of the organization's stored files with the session's token
 * (app/api/organizations/[id]/files/[fileId]/route.ts). Our files are never public.
 */
export const fileUrl = (orgId: string, fileId: string) =>
  `/api/organizations/${encodeURIComponent(orgId)}/files/${encodeURIComponent(fileId)}`;

/** An older backend sends no `attachments`; read that as none. */
const withAttachments =
  (orgId: string) =>
  (message: MessagePayload): Message => ({
    ...message,
    attachments: (message.attachments ?? []).map(
      ({ fileId, url, available, ...attachment }) => ({
        ...attachment,
        url: fileId ? fileUrl(orgId, fileId) : (url ?? ""),
        available: available ?? true,
      }),
    ),
  });

const conversationPath = (orgId: string, conversationId: string) =>
  `/api/organizations/${encodeURIComponent(orgId)}/conversations/${encodeURIComponent(conversationId)}`;

export const getConversation = (
  accessToken: string,
  orgId: string,
  conversationId: string,
) =>
  request<ConversationDetail>(conversationPath(orgId, conversationId), {
    accessToken,
  });

/** One page of messages, newest first. */
export const listMessages = (
  accessToken: string,
  orgId: string,
  conversationId: string,
  page: number,
  size: number,
) =>
  request<Page<MessagePayload>>(
    `${conversationPath(orgId, conversationId)}/messages?page=${page}&size=${size}`,
    { accessToken },
  ).then((result) => ({
    ...result,
    content: result.content.map(withAttachments(orgId)),
  }));

export const updateConversationStatus = (
  accessToken: string,
  orgId: string,
  conversationId: string,
  status: ConversationStatus,
) =>
  request<ConversationDetail>(conversationPath(orgId, conversationId), {
    method: "PATCH",
    body: { status },
    accessToken,
  });

export const MESSAGE_MAX_LENGTH = 1000;

/** Sends an agent reply through the conversation's channel. */
export const sendMessage = (
  accessToken: string,
  orgId: string,
  conversationId: string,
  text: string,
) =>
  request<Message>(`${conversationPath(orgId, conversationId)}/messages`, {
    method: "POST",
    body: { text },
    accessToken,
  });

/** Sends one file (multipart `file`) through the conversation's channel, as its own message. */
export const sendAttachment = (
  accessToken: string,
  orgId: string,
  conversationId: string,
  file: File,
) => {
  const form = new FormData();
  form.append("file", file);
  return request<MessagePayload>(
    `${conversationPath(orgId, conversationId)}/messages/attachments`,
    { method: "POST", form, accessToken },
  ).then(withAttachments(orgId));
};

/** Marks the conversation read (`unread: false`) or unread for the whole team. */
export const updateReadState = (
  accessToken: string,
  orgId: string,
  conversationId: string,
  unread: boolean,
) =>
  request<void>(`${conversationPath(orgId, conversationId)}/read-state`, {
    method: "PUT",
    body: { unread },
    accessToken,
  });

/** How many conversations of the organization are unread, for the browser tab title. */
export const fetchUnreadCount = (accessToken: string, orgId: string) =>
  request<{ count: number }>(
    `/api/organizations/${orgId}/conversations/unread-count`,
    {
      accessToken,
    },
  ).then((body) => body.count);

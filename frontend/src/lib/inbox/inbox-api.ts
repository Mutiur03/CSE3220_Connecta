import { request } from "../shared/api";
import type { Assignee } from "./assignment-api";
import type { Page } from "../org/org-api";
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
  unread: boolean;
  participantName: string | null;
  avatarUrl: string | null;
  lastMessagePreview: string | null;
  lastMessageAt: string | null;
  assignee: ListAssignee | null;
};

export type ListAssignee = Assignee & { online: boolean };

const withAssignee = (conversation: Conversation): Conversation => ({
  ...conversation,
  assignee: conversation.assignee ?? null,
});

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
  avatarUrl: string | null;
};

export type ConversationDetail = {
  id: string;
  organizationId: string;
  channel: InboxChannel;
  status: ConversationStatus;
  unread: boolean;
  participants: Participant[];
  assignee: Assignee | null;
  lastMessageAt: string | null;
  createdAt: string;
  updatedAt: string;
  replyEligibility: ReplyEligibility;
  replyWindowEndsAt: string | null;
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
  sentAt: string;
  senderId: string | null;
  senderName: string | null;
  status?: MessageStatus;
  failureReason?: FailureReason | null;
  attachments: Attachment[];
};

export type AttachmentKind = "IMAGE" | "VIDEO" | "AUDIO" | "FILE" | "LINK";

export type Attachment = {
  id: string;
  kind: AttachmentKind;
  url: string;
  fileName: string | null;
  contentType: string | null;
  available: boolean;
};

type AttachmentPayload = Omit<Attachment, "url" | "available"> & {
  url: string | null;
  fileId?: string | null;
  available?: boolean;
};

type MessagePayload = Omit<Message, "attachments"> & {
  attachments?: AttachmentPayload[];
};

export const fileUrl = (orgId: string, fileId: string) =>
  `/api/organizations/${encodeURIComponent(orgId)}/files/${encodeURIComponent(fileId)}`;

export const withAttachments =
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

export const MESSAGE_MAX_LENGTH = 1000;

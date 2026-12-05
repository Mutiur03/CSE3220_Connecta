import type { Metadata } from "next";
import { notFound } from "next/navigation";
import AssignmentPanel from "@/components/assignment-panel";
import ConversationHeader from "@/components/conversation-header";
import InboxShell from "@/components/inbox-shell";
import {
  LiveChannelHealth,
  LiveContactDetails,
  LiveConversationProvider,
} from "@/components/live-conversation";
import LiveInboxList from "@/components/live-inbox-list";
import MarkReadOnOpen from "@/components/mark-read-on-open";
import OptimisticThread, {
  ThreadMessages,
} from "@/components/optimistic-thread";
import ReplyComposer from "@/components/reply-composer";
import { listAssignments, listAvailability } from "@/lib/assignment-api";
import { MAX_PAGE_SIZE } from "@/lib/org-api";
import { section } from "@/lib/inventory-view";
import { sendAttachmentAction } from "@/lib/inbox-actions";
import { getConversation, listMessages } from "@/lib/inbox-api";
import {
  INBOX_CHANNEL_LABELS,
  MESSAGES_PAGE_SIZE,
  inboxHref,
  participantsLabel,
  threadHref,
} from "@/lib/inbox-view";
import { parsePageParam } from "@/lib/org-pagination";
import { isUuid } from "@/lib/org-validation";
import { loadOrganization, loadSession, notFoundOnMissing } from "../../data";
import { loadInboxList } from "../list-data";

const HISTORY_SIZE = 10;

type RouteParams = Promise<{ id: string; conversationId: string }>;
type SearchParams = Promise<Record<string, string | string[] | undefined>>;

export const metadata: Metadata = { title: "Conversation" };

export default async function ConversationPage({
  params,
  searchParams,
}: {
  params: RouteParams;
  searchParams: SearchParams;
}) {
  const { id, conversationId } = await params;
  if (!isUuid(id) || !isUuid(conversationId)) notFound();
  const query = await searchParams;
  const history = parsePageParam(query.history);
  const { user, accessToken } = await loadSession(id);
  // Only an admin may list the team and the history, so only then are those requests made; they run in
  // parallel with the rest, and each section fails on its own.
  const admin = loadOrganization(id).then(
    (organization) => organization.callerRole === "ADMIN",
  );
  const adminData = admin.then((isAdmin) =>
    isAdmin
      ? Promise.all([
          section(listAvailability(accessToken, id, 0, MAX_PAGE_SIZE)),
          section(
            listAssignments(accessToken, id, conversationId, 0, HISTORY_SIZE),
          ),
        ])
      : null,
  );
  const [list, conversation, messages, team] = await Promise.all([
    loadInboxList(accessToken, id, query),
    notFoundOnMissing(getConversation(accessToken, id, conversationId)),
    notFoundOnMissing(
      listMessages(
        accessToken,
        id,
        conversationId,
        history,
        MESSAGES_PAGE_SIZE,
      ),
    ),
    adminData,
  ]);

  const threadPath = `/organizations/${id}/inbox/${conversationId}`;
  const historyLink = (target: number) =>
    threadHref(threadPath, list.filters, list.page, target);
  const hasOlder = (history + 1) * messages.size < messages.totalElements;

  return (
    <LiveConversationProvider orgId={id} conversation={conversation}>
      <InboxShell
        threadOpen
        details={
          <LiveContactDetails
            conversation={conversation}
            assignmentControl={
              team && (
                <AssignmentPanel
                  orgId={id}
                  conversationId={conversationId}
                  currentId={conversation.assignee?.membershipId ?? null}
                  members={team[0].ok ? team[0].value.content : null}
                  history={team[1].ok ? team[1].value : null}
                />
              )
            }
          />
        }
        list={
          <LiveInboxList
            orgId={id}
            headingLevel={2}
            now={new Date()}
            selectedId={conversationId}
            {...list}
          />
        }
      >
        <MarkReadOnOpen
          orgId={id}
          conversationId={conversationId}
          unread={conversation.unread}
        />
        <ConversationHeader
          orgId={id}
          conversation={conversation}
          backHref={inboxHref(
            `/organizations/${id}/inbox`,
            list.filters,
            list.page,
          )}
          members={team?.[0].ok ? team[0].value.content : null}
        />

        <OptimisticThread
          key={conversationId}
          orgId={id}
          conversationId={conversationId}
          messages={messages.content}
          live={history === 0}
          sender={{ id: user.id, name: user.fullName }}
        >
          {/* column-reverse starts the scroll at the newest message, with no script. */}
          <div className="flex min-h-0 flex-1 flex-col-reverse overflow-y-auto overscroll-contain">
            <div className="mx-auto w-full max-w-[680px] px-4 py-6">
              <ThreadMessages
                now={new Date()}
                olderHref={hasOlder ? historyLink(history + 1) : undefined}
                newerHref={history > 0 ? historyLink(history - 1) : undefined}
                appName={INBOX_CHANNEL_LABELS[conversation.channel]}
              />
            </div>
          </div>

          <div className="px-4 pt-1 pb-4">
            <LiveChannelHealth
              health={conversation.channelHealth}
              orgId={id}
              isAdmin={await admin}
            />
            <div className="mx-auto w-full max-w-[680px]">
              <ReplyComposer
                attachAction={sendAttachmentAction.bind(
                  null,
                  id,
                  conversationId,
                )}
                productShare
                eligibility={conversation.replyEligibility}
                windowEndsAt={conversation.replyWindowEndsAt}
                recipient={`${participantsLabel(conversation.participants)} on ${INBOX_CHANNEL_LABELS[conversation.channel]}`}
              />
            </div>
          </div>
        </OptimisticThread>
      </InboxShell>
    </LiveConversationProvider>
  );
}

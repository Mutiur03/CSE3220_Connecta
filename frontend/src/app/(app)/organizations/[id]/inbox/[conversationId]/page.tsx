import type { Metadata } from "next";
import { notFound } from "next/navigation";
import AssignmentPanel from "@/components/inbox/assignment-panel";
import ConversationHeader from "@/components/inbox/conversation-header";
import InboxShell from "@/components/inbox/inbox-shell";
import {
  LiveChannelHealth,
  LiveContactDetails,
  LiveConversationProvider,
} from "@/components/inbox/live-conversation";
import LiveInboxList from "@/components/inbox/live-inbox-list";
import MarkReadOnOpen from "@/components/inbox/mark-read-on-open";
import OptimisticThread, {
  ThreadMessages,
} from "@/components/inbox/optimistic-thread";
import ReplyComposer from "@/components/inbox/reply-composer";
import OrderPanel from "@/components/order/order-panel";
import { listAssignments, listAvailability } from "@/lib/inbox/assignment-api";
import { MAX_PAGE_SIZE } from "@/lib/org/org-api";
import { placeOrder } from "@/lib/order/order-actions";
import { listOrders } from "@/lib/order/order-api";
import { listProducts } from "@/lib/product/product-api";
import { section } from "@/lib/product/inventory-view";
import { getConversation, listMessages } from "@/lib/inbox/inbox-api";
import {
  INBOX_CHANNEL_LABELS,
  MESSAGES_PAGE_SIZE,
  inboxHref,
  participantsLabel,
  threadHref,
} from "@/lib/inbox/inbox-view";
import { parsePageParam } from "@/lib/shared/org-pagination";
import { isUuid } from "@/lib/org/org-validation";
import { loadOrganization, loadSession, notFoundOnMissing } from "../../data";
import { loadInboxList } from "../list-data";

const HISTORY_SIZE = 10;
const ORDERS_SIZE = 10;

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
  const [list, conversation, messages, team, orders, products] =
    await Promise.all([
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
      section(listOrders(accessToken, id, conversationId, ORDERS_SIZE)),
      section(listProducts(accessToken, id, {}, 0, MAX_PAGE_SIZE)),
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
            orders={
              <OrderPanel
                key={conversationId}
                orgId={id}
                action={placeOrder.bind(null, id, conversationId)}
                orders={orders.ok ? orders.value.content : null}
                products={products.ok ? products.value.content : null}
                customerName={conversation.participants[0]?.displayName ?? ""}
              />
            }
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

import { countUnassigned, listConversations } from "@/lib/inbox/inbox-api";
import { parseInboxFilters } from "@/lib/inbox/inbox-view";
import { ORG_PAGE_SIZE, parsePageParam } from "@/lib/shared/org-pagination";
import { notFoundOnMissing } from "../data";

type SearchParams = Record<string, string | string[] | undefined>;

export async function loadInboxList(
  accessToken: string,
  orgId: string,
  query: SearchParams,
) {
  const page = parsePageParam(query.page);
  const filters = parseInboxFilters(query);
  const [conversations, unassignedCount] = await Promise.all([
    notFoundOnMissing(
      listConversations(accessToken, orgId, filters, page, ORG_PAGE_SIZE),
    ),
    countUnassigned(accessToken, orgId, filters).catch(() => null),
  ]);
  return { page, filters, conversations, unassignedCount };
}

export type InboxListData = Awaited<ReturnType<typeof loadInboxList>>;

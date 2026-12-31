import type { Metadata } from "next";
import Link from "next/link";
import { OrderTable } from "@/components/order/order-table";
import OrgPagination from "@/components/shared/org-pagination";
import { buttonClasses } from "@/components/ui/classes";
import { listOrganizationOrders } from "@/lib/order/order-api";
import {
  ORG_PAGE_SIZE,
  pageCount,
  pageHref,
  pageRange,
  parsePageParam,
} from "@/lib/shared/org-pagination";
import { loadOrganization, loadSession, notFoundOnMissing } from "../data";

type RouteParams = Promise<{ id: string }>;
type SearchParams = Promise<Record<string, string | string[] | undefined>>;

export const metadata: Metadata = { title: "Orders" };

export default async function OrdersPage({
  params,
  searchParams,
}: {
  params: RouteParams;
  searchParams: SearchParams;
}) {
  const { id } = await params;
  const page = parsePageParam((await searchParams).page);
  const { accessToken } = await loadSession(id);
  const [organization, orders] = await Promise.all([
    loadOrganization(id),
    notFoundOnMissing(
      listOrganizationOrders(accessToken, id, page, ORG_PAGE_SIZE),
    ),
  ]);

  const listPath = `/organizations/${id}/orders`;
  const range = pageRange(page, orders.size, orders.totalElements);
  const count = pageCount(orders.totalElements, orders.size);
  const pageLink = (target: number) => pageHref(listPath, {}, "page", target);

  return (
    <>
      <header className="flex flex-col gap-1">
        <Link
          href={`/organizations/${id}`}
          className="self-start text-sm text-secondary underline-offset-4 hover:underline"
        >
          {organization.name}
        </Link>
        <h1 className="text-display font-medium">Orders</h1>
        <p className="text-secondary">
          Orders taken from conversations, newest first
        </p>
      </header>

      {orders.totalElements === 0 ? (
        <div className="flex flex-col items-start gap-3 rounded-control border border-line p-4">
          <div className="flex flex-col gap-1">
            <p className="font-medium">No orders yet</p>
            <p className="text-sm text-secondary">
              Open a conversation and use New order in the contact details.
            </p>
          </div>
          <Link
            href={`/organizations/${id}/inbox`}
            className={buttonClasses("secondary")}
          >
            Open inbox
          </Link>
        </div>
      ) : (
        <div className="flex flex-col gap-3">
          <OrderTable orgId={id} orders={orders.content} />
          <div className="flex flex-wrap items-center justify-between gap-3">
            {range && (
              <p className="figure text-caption text-secondary">
                {range.from}–{range.to} of {orders.totalElements} orders
              </p>
            )}
            <OrgPagination
              label="Order pages"
              page={page}
              pageCount={count}
              previousHref={page > 0 ? pageLink(page - 1) : undefined}
              nextHref={page + 1 < count ? pageLink(page + 1) : undefined}
            />
          </div>
        </div>
      )}
    </>
  );
}

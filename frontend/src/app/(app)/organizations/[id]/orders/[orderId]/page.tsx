import type { Metadata } from "next";
import Link from "next/link";
import { notFound } from "next/navigation";
import type { ReactNode } from "react";
import { LocalTime } from "@/components/shared/local-time";
import { buttonClasses } from "@/components/ui/classes";
import { getOrder } from "@/lib/order/order-api";
import { isUuid } from "@/lib/org/org-validation";
import { formatPrice } from "@/lib/shared/format";
import { loadSession, notFoundOnMissing } from "../../data";

type RouteParams = Promise<{ id: string; orderId: string }>;

export const metadata: Metadata = { title: "Order" };

export default async function OrderPage({ params }: { params: RouteParams }) {
  const { id, orderId } = await params;
  if (!isUuid(orderId)) notFound();
  const { accessToken } = await loadSession(id);
  const order = await notFoundOnMissing(getOrder(accessToken, id, orderId));

  return (
    <>
      <header className="flex flex-wrap items-end justify-between gap-4">
        <div className="flex min-w-0 flex-col gap-1">
          <Link
            href={`/organizations/${id}/orders`}
            className="self-start text-sm text-secondary underline-offset-4 hover:underline"
          >
            Orders
          </Link>
          <h1 className="break-words text-display font-medium">
            {order.quantity} × {order.productName}
          </h1>
          <p className="text-secondary">
            Placed by {order.createdByName} on{" "}
            <LocalTime iso={order.createdAt} kind="dateTime" />
          </p>
        </div>
        <Link
          href={`/organizations/${id}/inbox/${order.conversationId}`}
          className={buttonClasses("secondary")}
        >
          Open conversation
        </Link>
      </header>

      <div className="grid gap-8 md:grid-cols-2 md:items-start">
        <Facts
          title="Items"
          facts={[
            {
              label: "Product",
              value: order.productId ? (
                <Link
                  href={`/organizations/${id}/products/${order.productId}`}
                  className="underline underline-offset-4"
                >
                  {order.productName}
                </Link>
              ) : (
                order.productName
              ),
            },
            {
              label: "Quantity",
              value: <span className="figure">{order.quantity}</span>,
            },
            {
              label: "Unit price",
              value: (
                <span className="figure">{formatPrice(order.unitPrice)}</span>
              ),
            },
            {
              label: "Total",
              value: (
                <span className="figure font-medium">
                  {formatPrice(order.unitPrice * order.quantity)}
                </span>
              ),
            },
          ]}
        />
        <Facts
          title="Delivery"
          facts={[
            { label: "Customer", value: order.customerName },
            {
              label: "Phone",
              value: (
                <a
                  href={`tel:${order.phone}`}
                  className="figure underline underline-offset-4"
                >
                  {order.phone}
                </a>
              ),
            },
            {
              label: "Address",
              value: (
                <span className="whitespace-pre-line">{order.address}</span>
              ),
            },
          ]}
        />
      </div>
    </>
  );
}

function Facts({
  title,
  facts,
}: {
  title: string;
  facts: { label: string; value: ReactNode }[];
}) {
  return (
    <section aria-label={title} className="flex flex-col gap-3">
      <h2 className="text-lg font-medium">{title}</h2>
      <dl className="flex flex-col divide-y divide-line-subtle rounded-control border border-line">
        {facts.map(({ label, value }) => (
          <div
            key={label}
            className="flex min-h-11 items-center justify-between gap-4 px-4 py-2"
          >
            <dt className="text-sm text-secondary">{label}</dt>
            <dd className="min-w-0 break-words text-right text-primary">
              {value}
            </dd>
          </div>
        ))}
      </dl>
    </section>
  );
}

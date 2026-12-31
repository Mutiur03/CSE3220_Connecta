import Link from "next/link";
import type { Order } from "@/lib/order/order-api";
import { formatPrice } from "@/lib/shared/format";
import { LocalTime } from "../shared/local-time";
import { tableClass } from "../shared/org-styles";
import { TableScroll } from "../ui/table-scroll";

const CELL = "px-4 py-2 align-middle";
const HEAD = "px-4 py-2 font-medium";

export function OrderTable({
  orgId,
  orders,
}: {
  orgId: string;
  orders: Order[];
}) {
  return (
    <TableScroll label="Orders">
      <table className={tableClass}>
        <thead className="border-b border-line whitespace-nowrap text-secondary">
          <tr>
            <th scope="col" className={HEAD}>
              Order
            </th>
            <th scope="col" className={HEAD}>
              Customer
            </th>
            <th scope="col" className={`${HEAD} text-right`}>
              Total
            </th>
            <th scope="col" className={HEAD}>
              Placed by
            </th>
            <th scope="col" className={`${HEAD} text-right`}>
              When
            </th>
          </tr>
        </thead>
        <tbody>
          {orders.map((order) => (
            <tr
              key={order.id}
              className="h-14 border-b border-line-subtle last:border-b-0"
            >
              <td className={CELL}>
                <Link
                  href={`/organizations/${orgId}/orders/${order.id}`}
                  className="text-primary underline-offset-4 hover:underline"
                >
                  {order.quantity} × {order.productName}
                </Link>
              </td>
              <td className={CELL}>
                <span className="flex flex-col">
                  <span>{order.customerName}</span>
                  <span className="text-caption text-secondary">
                    {order.phone}
                  </span>
                </span>
              </td>
              <td className={`figure ${CELL} text-right`}>
                {formatPrice(order.unitPrice * order.quantity)}
              </td>
              <td className={`${CELL} text-secondary`}>
                {order.createdByName}
              </td>
              <td
                className={`figure ${CELL} whitespace-nowrap text-right text-secondary`}
              >
                <LocalTime iso={order.createdAt} kind="dateTime" />
              </td>
            </tr>
          ))}
        </tbody>
      </table>
    </TableScroll>
  );
}

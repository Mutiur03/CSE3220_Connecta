"use client";

import Link from "next/link";
import { useActionState, useRef } from "react";
import type { Order } from "@/lib/order/order-api";
import { ORDER_FIELD_MAX_LENGTH } from "@/lib/order/order-validation";
import type { OrgActionState } from "@/lib/org/org-actions";
import type { Product } from "@/lib/product/product-api";
import { alertText } from "@/lib/shared/org-form-state";
import { LocalTime } from "../shared/local-time";
import { useFocusInvalidField } from "../shared/use-focus-invalid-field";
import { Alert } from "../ui/alert";
import { Button, PendingLabel } from "../ui/button";
import { Field, TextareaField } from "../ui/field";
import { Select } from "../ui/select";

type Props = {
  orgId: string;
  action: (
    previous: OrgActionState,
    formData: FormData,
  ) => Promise<OrgActionState>;
  products: Product[] | null;
  orders: Order[] | null;
  customerName: string;
};

export default function OrderPanel({
  orgId,
  action,
  products,
  orders,
  customerName,
}: Props) {
  const [state, formAction, pending] = useActionState(action, {});
  const formRef = useRef<HTMLFormElement>(null);
  useFocusInvalidField(formRef, state.errors);
  const value = (key: string, fallback = "") => state.values?.[key] ?? fallback;
  const alert = alertText(state);

  return (
    <section
      aria-labelledby="orders-title"
      className="flex flex-col gap-3 border-t border-line px-4 py-4"
    >
      <h2 id="orders-title" className="text-sm font-medium">
        Orders
      </h2>

      {orders === null ? (
        <p className="text-caption text-secondary">Orders did not load.</p>
      ) : (
        <ul className="flex flex-col">
          {orders.map((order) => (
            <li
              key={order.id}
              className="border-b border-line-subtle py-2 text-sm last:border-b-0"
            >
              <Link
                href={`/organizations/${orgId}/orders/${order.id}`}
                className="break-words text-primary underline underline-offset-4"
              >
                {order.quantity} × {order.productName}
              </Link>
              <p className="text-caption break-words text-secondary">
                {order.customerName}, {order.phone}, {order.address}
              </p>
              <p className="text-caption text-secondary">
                <LocalTime iso={order.createdAt} kind="dateTime" />
              </p>
            </li>
          ))}
        </ul>
      )}

      <details>
        <summary className="cursor-pointer text-sm font-medium text-primary">
          New order
        </summary>
        {products === null ? (
          <p className="pt-3 text-caption text-secondary">
            Products did not load.
          </p>
        ) : (
          <form
            ref={formRef}
            action={formAction}
            noValidate
            className="flex flex-col gap-3 pt-3"
          >
            <div className="flex flex-col gap-1">
              <label htmlFor="order-product" className="text-sm font-medium">
                Product
              </label>
              <Select
                key={value("productId")}
                id="order-product"
                name="productId"
                defaultValue={value("productId")}
                aria-invalid={state.errors?.productId ? true : undefined}
                aria-describedby={
                  state.errors?.productId ? "order-product-error" : undefined
                }
              >
                <option value="">Choose a product</option>
                {products.map((product) => (
                  <option
                    key={product.id}
                    value={product.id}
                    disabled={product.stockQuantity === 0}
                  >
                    {product.name} ({product.stockQuantity} left)
                  </option>
                ))}
              </Select>
              {state.errors?.productId && (
                <p id="order-product-error" className="text-sm text-danger">
                  {state.errors.productId}
                </p>
              )}
            </div>
            <Field
              id="order-quantity"
              name="quantity"
              label="Quantity"
              inputMode="numeric"
              autoComplete="off"
              defaultValue={value("quantity", "1")}
              error={state.errors?.quantity}
            />
            <Field
              id="order-customer"
              name="customerName"
              label="Customer name"
              autoComplete="off"
              maxLength={ORDER_FIELD_MAX_LENGTH.customerName}
              defaultValue={value("customerName", customerName)}
              error={state.errors?.customerName}
            />
            <Field
              id="order-phone"
              name="phone"
              label="Phone"
              type="tel"
              autoComplete="off"
              maxLength={ORDER_FIELD_MAX_LENGTH.phone}
              defaultValue={value("phone")}
              error={state.errors?.phone}
            />
            <TextareaField
              id="order-address"
              name="address"
              label="Address"
              rows={3}
              autoComplete="off"
              maxLength={ORDER_FIELD_MAX_LENGTH.address}
              defaultValue={value("address")}
              error={state.errors?.address}
            />
            <Button type="submit" variant="primary" disabled={pending}>
              <PendingLabel
                pending={pending}
                busy="Placing…"
                idle="Place order"
              />
            </Button>
            {state.notice && <Alert tone="success">{state.notice}</Alert>}
            {alert && <Alert tone="danger">{alert}</Alert>}
          </form>
        )}
      </details>
    </section>
  );
}

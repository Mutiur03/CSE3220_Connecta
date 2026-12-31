import type { Page } from "../org/org-api";
import { request } from "../shared/api";

export type Order = {
  id: string;
  conversationId: string;
  productId: string | null;
  productName: string;
  quantity: number;
  unitPrice: number;
  customerName: string;
  phone: string;
  address: string;
  createdByName: string;
  createdAt: string;
};

export type OrderInput = Pick<
  Order,
  "quantity" | "customerName" | "phone" | "address"
> & { productId: string };

const ordersPath = (orgId: string, conversationId: string) =>
  `/api/organizations/${encodeURIComponent(orgId)}/conversations/${encodeURIComponent(conversationId)}/orders`;

export const listOrders = (
  accessToken: string,
  orgId: string,
  conversationId: string,
  size: number,
) =>
  request<Page<Order>>(
    `${ordersPath(orgId, conversationId)}?page=0&size=${size}`,
    { accessToken },
  );

export const createOrder = (
  accessToken: string,
  orgId: string,
  conversationId: string,
  body: OrderInput,
) =>
  request<Order>(ordersPath(orgId, conversationId), {
    method: "POST",
    body,
    accessToken,
  });

const orgOrdersPath = (orgId: string) =>
  `/api/organizations/${encodeURIComponent(orgId)}/orders`;

export const listOrganizationOrders = (
  accessToken: string,
  orgId: string,
  page: number,
  size: number,
) =>
  request<Page<Order>>(`${orgOrdersPath(orgId)}?page=${page}&size=${size}`, {
    accessToken,
  });

export const getOrder = (accessToken: string, orgId: string, orderId: string) =>
  request<Order>(`${orgOrdersPath(orgId)}/${encodeURIComponent(orderId)}`, {
    accessToken,
  });

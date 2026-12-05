import { request } from "../shared/api";
import type { Page } from "../org/org-api";
import type { StockMovementType } from "./stock-validation";

export type StockMovement = {
  id: string;
  productId: string;
  productName: string;
  type: StockMovementType;
  quantityDelta: number;
  quantityAfter: number;
  reason: string | null;
  createdBy: { id: string; fullName: string } | null;
  createdAt: string;
};

export type StockMovementInput = {
  type: StockMovementType;
  quantity: number;
  reason: string | null;
};

const movementsPath = (orgId: string, productId: string) =>
  `/api/organizations/${encodeURIComponent(orgId)}/products/${encodeURIComponent(productId)}/stock-movements`;

export const listStockMovements = (
  accessToken: string,
  orgId: string,
  productId: string,
  page: number,
  size: number,
) =>
  request<Page<StockMovement>>(
    `${movementsPath(orgId, productId)}?page=${page}&size=${size}`,
    {
      accessToken,
    },
  );

export const recordStockMovement = (
  accessToken: string,
  orgId: string,
  productId: string,
  body: StockMovementInput,
) =>
  request<StockMovement>(movementsPath(orgId, productId), {
    method: "POST",
    body,
    accessToken,
  });

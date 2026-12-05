import { request } from "../shared/api";
import type { Page } from "../org/org-api";

export type InventorySummary = {
  productCount: number;
  totalUnits: number;
  stockValue: number;
  lowStockCount: number;
  outOfStockCount: number;
};

export type StockMovementType = "RECEIVE" | "ISSUE" | "ADJUST";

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

const inventoryPath = (orgId: string) =>
  `/api/organizations/${encodeURIComponent(orgId)}`;

export const getInventorySummary = (accessToken: string, orgId: string) =>
  request<InventorySummary>(`${inventoryPath(orgId)}/inventory/summary`, {
    accessToken,
  });

export const listStockMovements = (
  accessToken: string,
  orgId: string,
  page: number,
  size: number,
) =>
  request<Page<StockMovement>>(
    `${inventoryPath(orgId)}/stock-movements?page=${page}&size=${size}`,
    { accessToken },
  );

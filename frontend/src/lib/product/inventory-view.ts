import { formatPrice } from "../shared/format";
import type { StockMovementType } from "./inventory-api";
import { productsHref } from "./product-validation";

export const ALERT_LIST_SIZE = 10;
export const RECENT_MOVEMENTS_SIZE = 10;

const MOVEMENT_TYPE_LABELS: Record<StockMovementType, string> = {
  RECEIVE: "Received",
  ISSUE: "Issued",
  ADJUST: "Adjusted",
};

export const formatStockValue = (value: number): string => formatPrice(value);

export const formatCount = (count: number): string =>
  count.toLocaleString("en-US");

export const movementTypeLabel = (type: StockMovementType): string =>
  MOVEMENT_TYPE_LABELS[type];

export function formatQuantityDelta(delta: number): string {
  if (delta > 0) return `+${delta}`;
  if (delta < 0) return `-${Math.abs(delta)}`;
  return "0";
}

export function stockLine(quantity: number, reorderLevel: number): string {
  const left = quantity > 0 ? `${formatCount(quantity)} left` : "None left";
  return `${left}, reorder at ${formatCount(reorderLevel)}`;
}

export function inventoryLinks(orgId: string) {
  const products = `/organizations/${orgId}/products`;
  return {
    products,
    newProduct: `${products}/new`,
    lowStock: productsHref(products, { stockStatus: "LOW_STOCK" }),
    outOfStock: productsHref(products, { stockStatus: "OUT_OF_STOCK" }),
    product: (productId: string) => `${products}/${productId}`,
  };
}

export type Section<T> = { ok: true; value: T } | { ok: false };

export const section = <T>(pending: Promise<T>): Promise<Section<T>> =>
  pending.then(
    (value): Section<T> => ({ ok: true, value }),
    (error): Section<T> => {
      console.error("section load failed", error);
      return { ok: false };
    },
  );

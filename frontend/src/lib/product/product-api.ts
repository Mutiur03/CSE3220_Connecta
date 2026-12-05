import { request } from "../shared/api";
import { listAllCategories } from "./category-api";
import type { Page } from "../org/org-api";
import {
  productListQuery,
  type ProductFilters,
  type StockStatus,
} from "./product-validation";

export type Product = {
  id: string;
  name: string;
  description: string | null;
  categoryId: string | null;
  categoryName: string | null;
  sku: string | null;
  unitPrice: number;
  stockQuantity: number;
  reorderLevel: number;
  stockStatus: StockStatus;
  createdAt: string;
  updatedAt: string;
};

export type ProductInput = {
  name: string;
  description: string | null;
  categoryId: string | null;
  sku: string | null;
  unitPrice: number;
  reorderLevel: number;
};

export type CategoryOption = { id: string; name: string };

const productsPath = (orgId: string) =>
  `/api/organizations/${encodeURIComponent(orgId)}/products`;

export const listProducts = (
  accessToken: string,
  orgId: string,
  filters: ProductFilters,
  page: number,
  size: number,
) =>
  request<Page<Product>>(
    `${productsPath(orgId)}?${productListQuery(filters, page, size)}`,
    { accessToken },
  );

export const listCategoryOptions = (accessToken: string, orgId: string) =>
  listAllCategories(accessToken, orgId).then((categories) =>
    categories.map(({ id, name }): CategoryOption => ({ id, name })),
  );

export const getProduct = (
  accessToken: string,
  orgId: string,
  productId: string,
) =>
  request<Product>(`${productsPath(orgId)}/${encodeURIComponent(productId)}`, {
    accessToken,
  });

export const createProduct = (
  accessToken: string,
  orgId: string,
  body: ProductInput,
) =>
  request<Product>(productsPath(orgId), { method: "POST", body, accessToken });

export const updateProduct = (
  accessToken: string,
  orgId: string,
  productId: string,
  body: ProductInput,
) =>
  request<Product>(`${productsPath(orgId)}/${encodeURIComponent(productId)}`, {
    method: "PUT",
    body,
    accessToken,
  });

export const deleteProduct = (
  accessToken: string,
  orgId: string,
  productId: string,
) =>
  request<void>(`${productsPath(orgId)}/${encodeURIComponent(productId)}`, {
    method: "DELETE",
    accessToken,
  });

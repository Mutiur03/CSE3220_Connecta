import type { Message } from "../inbox/inbox-api";
import type { Page } from "../org/org-api";
import type { StockStatus } from "./product-validation";

export type ShareCandidate = {
  id: string;
  name: string;
  sku: string | null;
  unitPrice: number;
  stockStatus: StockStatus;
  imageUrl: string | null;
};

export type ShareSearchResult = Page<ShareCandidate>;

export type ShareProductPreview = {
  productId: string;
  text: string;
  imageUrl: string | null;
};

export type ProductShareResult = { messages: Message[] };

export const SHARE_SEARCH_SIZE = 20;

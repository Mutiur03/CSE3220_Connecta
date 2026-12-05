import { ApiError } from "../shared/api";
import type { Product } from "./product-api";
import {
  listProductImages,
  productImageSrc,
  type ProductImage,
} from "./product-image-api";

const isNotFound = (error: unknown) =>
  error instanceof ApiError && error.status === 404;

const noImagesIfGone = (error: unknown): ProductImage[] => {
  if (isNotFound(error)) return [];
  throw error;
};

const firstByPosition = (images: ProductImage[]) =>
  images.reduce((first, image) =>
    image.position < first.position ? image : first,
  );

export async function firstImageSources(
  accessToken: string,
  orgId: string,
  products: Pick<Product, "id">[],
): Promise<Record<string, string>> {
  const lists = await Promise.all(
    products.map((product) =>
      listProductImages(accessToken, orgId, product.id).catch(noImagesIfGone),
    ),
  );
  const sources: Record<string, string> = {};
  products.forEach((product, index) => {
    const images = lists[index];
    if (images.length > 0) {
      sources[product.id] = productImageSrc(
        orgId,
        product.id,
        firstByPosition(images).id,
      );
    }
  });
  return sources;
}

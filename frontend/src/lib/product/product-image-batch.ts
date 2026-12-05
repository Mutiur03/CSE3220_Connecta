import {
  IMAGE_LIMIT_MESSAGE,
  PRODUCT_IMAGE_LIMIT,
  validateProductImage,
} from "./product-image-validation";

export type UploadResult = { ok: true } | { ok: false; reason: string };

export type FileOutcome = { name: string; added: boolean; reason?: string };

type BatchOptions = {
  existing: number;
  upload: (file: File) => Promise<UploadResult>;
  onProgress?: (position: number, total: number) => void;
};

export async function uploadImageBatch(
  files: File[],
  options: BatchOptions,
): Promise<FileOutcome[]> {
  const outcomes: FileOutcome[] = [];
  let added = 0;
  for (const [index, file] of files.entries()) {
    const refusal =
      validateProductImage(file) ?? limitRefusal(options.existing + added);
    if (refusal) {
      outcomes.push({ name: file.name, added: false, reason: refusal });
      continue;
    }
    options.onProgress?.(index + 1, files.length);
    const result = await options.upload(file);
    if (result.ok) added += 1;
    outcomes.push(
      result.ok
        ? { name: file.name, added: true }
        : { name: file.name, added: false, reason: result.reason },
    );
  }
  return outcomes;
}

function limitRefusal(imagesNow: number): string | undefined {
  return imagesNow >= PRODUCT_IMAGE_LIMIT ? IMAGE_LIMIT_MESSAGE : undefined;
}

export function uploadSummary(added: number, total: number): string {
  if (total === 1) return added === 1 ? "Image added." : "Image not added.";
  if (added === total) return `${added} images added.`;
  return `${added} of ${total} images added.`;
}

export function fileNamesLabel(files: File[]): string {
  return files.length === 0
    ? "No images chosen"
    : files.map((file) => file.name).join(", ");
}

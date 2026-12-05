import type { Metadata } from "next";
import { notFound, redirect } from "next/navigation";
import Link from "next/link";
import CategoryForm from "@/components/product/category-form";
import { updateCategory } from "@/lib/product/category-actions";
import { getCategory } from "@/lib/product/category-api";
import { canManageCategories } from "@/lib/product/category-permissions";
import { LocalTime } from "@/components/shared/local-time";
import { isUuid } from "@/lib/org/org-validation";
import {
  loadOrganization,
  loadSession,
  notFoundOnMissing,
} from "../../../data";

type RouteParams = Promise<{ id: string; categoryId: string }>;

export const metadata: Metadata = { title: "Edit category" };

export default async function EditCategoryPage({
  params,
}: {
  params: RouteParams;
}) {
  const { id, categoryId } = await params;
  if (!isUuid(categoryId)) notFound();
  const organization = await loadOrganization(id);
  const categoriesHref = `/organizations/${id}/categories`;
  if (!canManageCategories(organization.callerRole)) redirect(categoriesHref);

  const { accessToken } = await loadSession(id);
  const category = await notFoundOnMissing(
    getCategory(accessToken, id, categoryId),
  );

  return (
    <>
      <header className="flex flex-col gap-1">
        <Link
          href={categoriesHref}
          className="self-start text-sm text-secondary underline-offset-4 hover:underline"
        >
          Categories
        </Link>
        <h1 className="break-words text-display font-medium">
          Edit {category.name}
        </h1>
        <p className="figure text-caption text-secondary">
          Created <LocalTime iso={category.createdAt} kind="date" />, updated{" "}
          <LocalTime iso={category.updatedAt} kind="date" />
        </p>
      </header>
      <CategoryForm
        action={updateCategory.bind(null, id, categoryId)}
        defaultName={category.name}
        defaultDescription={category.description ?? ""}
        submitLabel="Save category"
        busyLabel="Saving…"
        cancelHref={categoriesHref}
      />
    </>
  );
}
